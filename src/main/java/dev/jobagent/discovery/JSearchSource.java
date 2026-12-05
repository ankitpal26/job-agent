package dev.jobagent.discovery;

import com.fasterxml.jackson.databind.JsonNode;
import dev.jobagent.config.AgentProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * JSearch (RapidAPI) aggregates Google for Jobs, which indexes LinkedIn, Naukri, Indeed,
 * Glassdoor and company career pages. Free tier: ~200 requests/month — enough for a few
 * queries a day. Sign up at rapidapi.com, subscribe to "JSearch", copy the key.
 */
@Slf4j
@Component
public class JSearchSource implements JobSource {

    private final AgentProperties props;
    private final RestClient http;

    public JSearchSource(AgentProperties props, RestClient.Builder builder) {
        this.props = props;
        var cfg = props.discovery().jsearch();
        this.http = builder.baseUrl("https://" + cfg.host())
                .defaultHeader("X-RapidAPI-Key", cfg.apiKey())
                .defaultHeader("X-RapidAPI-Host", cfg.host())
                .build();
    }

    @Override public String name() { return "JSEARCH"; }

    @Override
    public boolean enabled() {
        var cfg = props.discovery().jsearch();
        return cfg.enabled() && cfg.apiKey() != null && !cfg.apiKey().isBlank();
    }

    @Override
    public List<RawJob> fetch() {
        List<RawJob> out = new ArrayList<>();
        for (String query : props.discovery().queries()) {
            JsonNode res = http.get()
                    .uri(u -> u.path("/search")
                            .queryParam("query", query)
                            .queryParam("page", 1)
                            .queryParam("num_pages", 1)
                            .queryParam("country", "in")
                            .queryParam("date_posted", props.discovery().datePosted())
                            .build())
                    .retrieve()
                    .body(JsonNode.class);
            if (res == null || !res.has("data")) continue;
            for (JsonNode j : res.get("data")) {
                out.add(new RawJob(
                        "JSEARCH/" + text(j, "job_publisher"),
                        text(j, "job_id"),
                        text(j, "job_title"),
                        text(j, "employer_name"),
                        joinNonBlank(text(j, "job_city"), text(j, "job_state"), text(j, "job_country")),
                        j.path("job_is_remote").asBoolean(false),
                        text(j, "job_description"),
                        text(j, "job_apply_link"),
                        parseDate(text(j, "job_posted_at_datetime_utc"))));
            }
            log.info("JSearch '{}' -> {} results", query, res.get("data").size());
        }
        return out;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String joinNonBlank(String... parts) {
        return String.join(", ", java.util.Arrays.stream(parts).filter(p -> p != null && !p.isBlank()).toList());
    }

    private static LocalDate parseDate(String iso) {
        try {
            return iso == null ? null : OffsetDateTime.parse(iso).toLocalDate();
        } catch (Exception e) {
            return null;
        }
    }
}
