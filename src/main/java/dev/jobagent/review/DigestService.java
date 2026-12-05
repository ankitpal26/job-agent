package dev.jobagent.review;

import dev.jobagent.domain.Job;
import dev.jobagent.domain.JobRepository;
import dev.jobagent.domain.JobStatus;
import dev.jobagent.gmail.GmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * AGENT 3a — the "ask me" step. One email a day to yourself:
 * what's waiting for approval, which follow-ups are drafted, and who replied.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DigestService {

    private final JobRepository jobs;
    private final GmailService gmail;

    @Value("${agent.review-url:http://localhost:8080/review}")
    private String reviewUrl;

    public void send() throws Exception {
        List<Job> pending = jobs.findByStatusOrderByMatchScoreDesc(JobStatus.PENDING_REVIEW);
        List<Job> followUps = jobs.findByStatusOrderByMatchScoreDesc(JobStatus.FOLLOWUP_PENDING_REVIEW);
        Instant since = Instant.now().minus(1, ChronoUnit.DAYS);
        List<Job> replies = jobs.findByStatusOrderByMatchScoreDesc(JobStatus.REPLIED).stream()
                .filter(j -> j.getRepliedAt() != null && j.getRepliedAt().isAfter(since)).toList();
        List<Job> portal = jobs.findByStatusOrderByMatchScoreDesc(JobStatus.PORTAL_ONLY).stream()
                .filter(j -> j.getCreatedAt().isAfter(since)).toList();

        if (pending.isEmpty() && followUps.isEmpty() && replies.isEmpty() && portal.isEmpty()) {
            log.info("Nothing for the digest today");
            return;
        }

        StringBuilder html = new StringBuilder("<div style='font-family:Arial,sans-serif;font-size:14px'>");
        if (!replies.isEmpty()) {
            html.append("<h3>🎉 Replies (").append(replies.size()).append(")</h3>").append(list(replies));
        }
        html.append("<h3>Drafts waiting for your approval (").append(pending.size()).append(")</h3>")
            .append(list(pending))
            .append("<h3>Follow-ups waiting for your approval (").append(followUps.size()).append(")</h3>")
            .append(list(followUps))
            .append("<p><a href='").append(reviewUrl).append("'>Open the review page</a> · ")
            .append("or set Approved = Y/N in the sheet · edit any draft directly in Gmail Drafts.</p>");
        if (!portal.isEmpty()) {
            html.append("<h3>Good matches with no HR email — apply via portal (").append(portal.size()).append(")</h3>")
                .append(list(portal));
        }
        html.append("</div>");

        gmail.sendToSelf("Job agent: %d drafts, %d follow-ups, %d replies"
                .formatted(pending.size(), followUps.size(), replies.size()), html.toString());
    }

    private static String list(List<Job> jobs) {
        if (jobs.isEmpty()) return "<p><i>none</i></p>";
        StringBuilder sb = new StringBuilder("<ul>");
        for (Job j : jobs) {
            sb.append("<li><b>").append(esc(j.getRole())).append("</b> — ").append(esc(j.getCompany()))
              .append(" (").append(esc(j.getWorkType())).append(", match ").append(j.getMatchScore()).append(")");
            if (j.getJobUrl() != null) sb.append(" <a href='").append(esc(j.getJobUrl())).append("'>listing</a>");
            sb.append("</li>");
        }
        return sb.append("</ul>").toString();
    }

    private static String esc(String s) { return s == null ? "" : HtmlUtils.htmlEscape(s); }
}
