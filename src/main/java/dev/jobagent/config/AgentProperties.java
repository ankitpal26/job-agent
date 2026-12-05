package dev.jobagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

import java.util.List;

@ConfigurationProperties(prefix = "agent")
public record AgentProperties(
        Candidate candidate,
        Discovery discovery,
        Send send,
        FollowUp followup,
        Google google,
        String outputDir,
        String resumeFontsDir
) {
    public record Candidate(String name, String email, String phone, Resource masterResume) {}

    public record Discovery(List<String> queries, String datePosted, int minMatchScore,
                            JSearch jsearch, AlertEmails alertEmails) {}

    public record JSearch(boolean enabled, String apiKey, String host) {}

    public record AlertEmails(boolean enabled, String gmailQuery) {}

    public record Send(int dailyCap, boolean dryRun) {}

    public record FollowUp(int firstAfterDays, int secondAfterDays, int maxFollowups, int closeAfterDays) {}

    public record Google(String credentialsFile, String tokensDir, String spreadsheetId, String sheetName) {}
}
