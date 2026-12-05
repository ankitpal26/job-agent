package dev.jobagent.discovery;

import dev.jobagent.config.AgentProperties;
import dev.jobagent.gmail.GmailService;
import dev.jobagent.llm.Prompts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The legitimate way to get LinkedIn + Naukri listings: subscribe to their job alerts
 * ("Java Backend Developer", your cities, your experience band), then let this source read
 * those alert emails from your inbox and extract each listing with the LLM.
 *
 * Alert emails carry title/company/location/link but rarely the full JD or an HR email,
 * so most of these rows become PORTAL_ONLY. That's expected.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertEmailSource implements JobSource {

    private final AgentProperties props;
    private final GmailService gmail;
    private final ChatClient llm;
    private final Prompts prompts;

    record AlertJob(String role, String company, String location, String url, String snippet, String platform) {}

    @Override public String name() { return "ALERT_EMAIL"; }

    @Override public boolean enabled() { return props.discovery().alertEmails().enabled(); }

    @Override
    public List<RawJob> fetch() throws Exception {
        List<RawJob> out = new ArrayList<>();
        for (String body : gmail.searchBodies(props.discovery().alertEmails().gmailQuery(), 20)) {
            List<AlertJob> parsed = llm.prompt()
                    .system(prompts.get("extract-alert-email"))
                    .user(body.length() > 30000 ? body.substring(0, 30000) : body)
                    .call()
                    .entity(new ParameterizedTypeReference<List<AlertJob>>() {});
            if (parsed == null) continue;
            for (AlertJob a : parsed) {
                out.add(new RawJob(
                        (a.platform() == null ? "ALERT" : a.platform().toUpperCase()) + "_ALERT",
                        a.url(), a.role(), a.company(), a.location(), null,
                        a.snippet(), a.url(), LocalDate.now()));
            }
        }
        log.info("Alert emails -> {} listings", out.size());
        return out;
    }
}
