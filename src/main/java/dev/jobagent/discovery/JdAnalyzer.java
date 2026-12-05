package dev.jobagent.discovery;

import dev.jobagent.llm.Prompts;
import dev.jobagent.prep.MasterResume;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** One LLM call per job: pull structured fields out of the JD and score fit against your profile. */
@Component
@RequiredArgsConstructor
public class JdAnalyzer {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private final ChatClient llm;
    private final Prompts prompts;
    private final MasterResume resume;

    public record JdAnalysis(
            String workType,          // REMOTE | HYBRID | ONSITE | UNKNOWN
            String experience,        // e.g. "2-4 years"
            List<String> keySkills,
            String hrName,
            String hrEmail,
            String hrPhone,
            int matchScore,           // 0-100
            String matchReason
    ) {}

    public JdAnalysis analyze(RawJob job) {
        String jd = job.description() == null ? "" : job.description();
        JdAnalysis a = llm.prompt()
                .system(prompts.get("analyze-jd", Map.of("profile", resume.profileSummary())))
                .user("""
                        ROLE: %s
                        COMPANY: %s
                        LOCATION: %s
                        REMOTE FLAG: %s

                        JOB DESCRIPTION:
                        %s
                        """.formatted(job.role(), job.company(), job.location(), job.remote(),
                        jd.length() > 20000 ? jd.substring(0, 20000) : jd))
                .call()
                .entity(JdAnalysis.class);
        return guardAgainstInventedContacts(a, jd);
    }

    /**
     * LLMs sometimes "helpfully" invent hr@company.com. Only keep an email that literally
     * appears in the JD text; otherwise fall back to a regex hit, or nothing.
     */
    private JdAnalysis guardAgainstInventedContacts(JdAnalysis a, String jd) {
        String email = a.hrEmail();
        if (email != null && !jd.toLowerCase().contains(email.toLowerCase())) email = null;
        if (email == null) {
            var m = EMAIL.matcher(jd);
            email = m.find() ? m.group() : null;
        }
        String phoneDigits = a.hrPhone() == null ? "" : a.hrPhone().replaceAll("\\D", "");
        String phone = phoneDigits.length() >= 8 && jd.replaceAll("\\D", "").contains(phoneDigits)
                ? a.hrPhone() : null;
        return new JdAnalysis(a.workType(), a.experience(), a.keySkills(), a.hrName(), email, phone,
                a.matchScore(), a.matchReason());
    }
}
