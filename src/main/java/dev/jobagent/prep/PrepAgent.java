package dev.jobagent.prep;

import dev.jobagent.domain.Job;
import dev.jobagent.domain.JobRepository;
import dev.jobagent.domain.JobStatus;
import dev.jobagent.gmail.GmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.file.Path;

/**
 * AGENT 2 — Prep.
 * For each NEW job (good fit + has an HR email): tailor resume -> render PDF -> draft email
 * -> save as a Gmail draft with the PDF attached -> PENDING_REVIEW.
 * Nothing is sent here.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PrepAgent {

    private final JobRepository jobs;
    private final ResumeTailor tailor;
    private final ResumeRenderer renderer;
    private final EmailDrafter drafter;
    private final GmailService gmail;

    public record Result(int prepared, int failed) {}

    public Result run() {
        int ok = 0, failed = 0;
        for (Job job : jobs.findByStatusOrderByMatchScoreDesc(JobStatus.NEW)) {
            try {
                prepare(job);
                ok++;
            } catch (Exception e) {
                failed++;
                job.setNotes("Prep failed: " + e.getMessage());
                jobs.save(job);
                log.error("Prep failed for job {}", job.getId(), e);
            }
        }
        log.info("Prep done: {} drafted, {} failed", ok, failed);
        return new Result(ok, failed);
    }

    public void prepare(Job job) throws Exception {
        var resume = tailor.tailor(job);
        Path pdf = renderer.render(job, resume);
        var email = drafter.firstEmail(job, resume);

        String draftId = gmail.createDraft(job.getHrEmail(), email.subject(), email.body(), pdf, null, null);

        job.setResumePath(pdf.toString());
        job.setEmailSubject(email.subject());
        job.setEmailBody(email.body());
        job.setGmailDraftId(draftId);
        job.setNotes(null);
        job.moveTo(JobStatus.PENDING_REVIEW);
        jobs.save(job);
    }
}
