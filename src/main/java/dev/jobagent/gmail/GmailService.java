package dev.jobagent.gmail;

import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Draft;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import dev.jobagent.config.AgentProperties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

/**
 * Thin wrapper over the Gmail API. Everything goes out as a DRAFT first, so you can open it in
 * Gmail, edit it, and the sender will send your edited version.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GmailService {

    private static final String ME = "me";
    private final Gmail gmail;
    private final AgentProperties props;

    public record SentInfo(String gmailMessageId, String threadId, String rfcMessageId) {}

    /** Creates a draft. Pass threadId + inReplyTo to make it a reply in an existing thread (follow-ups). */
    public String createDraft(String to, String subject, String body, Path attachment,
                              String threadId, String inReplyTo) throws Exception {
        MimeMessage mime = new MimeMessage(Session.getDefaultInstance(new Properties()));
        var helper = new MimeMessageHelper(mime, attachment != null, "UTF-8");
        helper.setFrom(props.candidate().email());
        helper.setTo(to);
        helper.setSubject(subject);
        helper.setText(body, false);
        if (attachment != null) {
            helper.addAttachment(attachment.getFileName().toString(), attachment.toFile());
        }
        if (inReplyTo != null) {
            mime.setHeader("In-Reply-To", inReplyTo);
            mime.setHeader("References", inReplyTo);
        }
        var message = new Message().setRaw(encode(mime));
        if (threadId != null) message.setThreadId(threadId);

        Draft draft = gmail.users().drafts().create(ME, new Draft().setMessage(message)).execute();
        log.info("Draft {} created for {}", draft.getId(), to);
        return draft.getId();
    }

    /** False if you deleted the draft in Gmail (treated as "don't send"). */
    public boolean draftExists(String draftId) throws IOException {
        try {
            gmail.users().drafts().get(ME, draftId).setFormat("minimal").execute();
            return true;
        } catch (GoogleJsonResponseException e) {
            if (e.getStatusCode() == 404) return false;
            throw e;
        }
    }

    public void deleteDraft(String draftId) throws IOException {
        if (draftId != null && draftExists(draftId)) gmail.users().drafts().delete(ME, draftId).execute();
    }

    /** Reads the draft back so the sheet / review page shows your edits, not the original. */
    public Optional<String> draftTo(String draftId) throws IOException {
        Draft d = gmail.users().drafts().get(ME, draftId).setFormat("metadata").execute();
        return header(d.getMessage().getPayload(), "To");
    }

    public SentInfo sendDraft(String draftId) throws IOException {
        Message sent = gmail.users().drafts().send(ME, new Draft().setId(draftId)).execute();
        Message meta = gmail.users().messages().get(ME, sent.getId())
                .setFormat("metadata").setMetadataHeaders(List.of("Message-ID")).execute();
        String rfcId = header(meta.getPayload(), "Message-ID").orElse(null);
        return new SentInfo(sent.getId(), sent.getThreadId(), rfcId);
    }

    /** True when anyone other than you has written in the thread. */
    public boolean threadHasReply(String threadId) throws IOException {
        var thread = gmail.users().threads().get(ME, threadId)
                .setFormat("metadata").setMetadataHeaders(List.of("From")).execute();
        String me = props.candidate().email().toLowerCase();
        return thread.getMessages().stream()
                .map(m -> header(m.getPayload(), "From").orElse("").toLowerCase())
                .anyMatch(from -> !from.contains(me));
    }

    /** Plain send, used only for the digest to yourself. */
    public void sendToSelf(String subject, String html) throws Exception {
        MimeMessage mime = new MimeMessage(Session.getDefaultInstance(new Properties()));
        var helper = new MimeMessageHelper(mime, false, "UTF-8");
        helper.setFrom(props.candidate().email());
        helper.setTo(props.candidate().email());
        helper.setSubject(subject);
        helper.setText(html, true);
        gmail.users().messages().send(ME, new Message().setRaw(encode(mime))).execute();
    }

    /** Full text of messages matching a Gmail search, e.g. job-alert emails. */
    public List<String> searchBodies(String query, int max) throws IOException {
        var list = gmail.users().messages().list(ME).setQ(query).setMaxResults((long) max).execute();
        List<String> bodies = new ArrayList<>();
        if (list.getMessages() == null) return bodies;
        for (Message ref : list.getMessages()) {
            Message full = gmail.users().messages().get(ME, ref.getId()).setFormat("full").execute();
            String subject = header(full.getPayload(), "Subject").orElse("");
            bodies.add("Subject: " + subject + "\n\n" + extractText(full.getPayload()));
        }
        return bodies;
    }

    // ---------- helpers ----------

    private static String encode(MimeMessage mime) throws Exception {
        var out = new ByteArrayOutputStream();
        mime.writeTo(out);
        return Base64.getUrlEncoder().encodeToString(out.toByteArray());
    }

    private static Optional<String> header(MessagePart part, String name) {
        if (part == null || part.getHeaders() == null) return Optional.empty();
        return part.getHeaders().stream()
                .filter(h -> h.getName().equalsIgnoreCase(name))
                .map(MessagePartHeader::getValue)
                .findFirst();
    }

    private static String extractText(MessagePart part) {
        if (part == null) return "";
        StringBuilder sb = new StringBuilder();
        String mime = part.getMimeType() == null ? "" : part.getMimeType();
        if ((mime.equals("text/plain") || mime.equals("text/html"))
                && part.getBody() != null && part.getBody().getData() != null) {
            String text = new String(Base64.getUrlDecoder().decode(part.getBody().getData()), StandardCharsets.UTF_8);
            // crude HTML strip; the LLM handles the rest
            sb.append(mime.equals("text/html") ? text.replaceAll("(?s)<style.*?</style>", "")
                    .replaceAll("<a [^>]*href=\"([^\"]+)\"[^>]*>", " [$1] ")
                    .replaceAll("<[^>]+>", " ") : text);
        }
        if (part.getParts() != null) {
            // prefer plain text when both alternatives exist
            boolean hasPlain = part.getParts().stream().anyMatch(p -> "text/plain".equals(p.getMimeType()));
            for (MessagePart p : part.getParts()) {
                if (hasPlain && "text/html".equals(p.getMimeType())) continue;
                sb.append(extractText(p));
            }
        }
        return sb.toString().replaceAll("[ \\t]+", " ").replaceAll("\\n{3,}", "\n\n");
    }
}
