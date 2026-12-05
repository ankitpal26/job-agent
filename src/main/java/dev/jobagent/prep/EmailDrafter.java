package dev.jobagent.prep;

import dev.jobagent.config.AgentProperties;
import dev.jobagent.domain.Job;
import dev.jobagent.llm.Prompts;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class EmailDrafter {

    private final ChatClient llm;
    private final Prompts prompts;
    private final MasterResume master;
    private final AgentProperties props;

    public record Email(String subject, String body) {}

    public Email firstEmail(Job job, ResumeTailor.TailoredResume resume) {
        return llm.prompt()
                .system(prompts.get("draft-email", candidateVars()))
                .user("""
                        ROLE: %s
                        COMPANY: %s
                        HR NAME (may be empty): %s
                        WHY I MATCH (from screening): %s
                        TAILORED SUMMARY: %s
                        TOP SKILLS: %s

                        JOB DESCRIPTION:
                        %s
                        """.formatted(job.getRole(), job.getCompany(), nz(job.getHrName()), nz(job.getMatchReason()),
                        resume.summary(), String.join(", ", resume.topSkills()), clip(job.getJobDescription())))
                .call()
                .entity(Email.class);
    }

    public Email followUp(Job job) {
        return llm.prompt()
                .system(prompts.get("draft-followup", candidateVars()))
                .user("""
                        FOLLOW-UP NUMBER: %d of %d
                        ROLE: %s
                        COMPANY: %s
                        HR NAME (may be empty): %s
                        ORIGINAL EMAIL I SENT:
                        %s
                        """.formatted(job.getFollowUpCount() + 1, props.followup().maxFollowups(),
                        job.getRole(), job.getCompany(), nz(job.getHrName()), nz(job.getEmailBody())))
                .call()
                .entity(Email.class);
    }

    private Map<String, String> candidateVars() {
        var d = master.getData();
        return Map.of("name", d.name(), "phone", nz(d.phone()), "linkedin", nz(d.linkedin()),
                "title", nz(d.title()));
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static String clip(String s) { return s == null ? "" : s.length() > 8000 ? s.substring(0, 8000) : s; }
}
