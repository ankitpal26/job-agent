package dev.jobagent.discovery;

import java.time.LocalDate;

/** What a source hands to the Discovery agent, before LLM enrichment. */
public record RawJob(
        String source,
        String externalId,
        String role,
        String company,
        String location,
        Boolean remote,
        String description,
        String url,
        LocalDate postedDate
) {}
