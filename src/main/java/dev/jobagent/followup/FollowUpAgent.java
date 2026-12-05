package dev.jobagent.followup;

import dev.jobagent.config.AgentProperties;
import dev.jobagent.domain.Job;
import dev.jobagent.domain.JobRepository;
import dev.jobagent.domain.JobStatus;
import dev.jobagent.gmail.GmailService;
import dev.jobagent.prep.EmailDrafter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;

/**
 * AGENT 4 — Follow-up. Runs every day, but only acts when something is due:
 *  1. Any reply in the thread -> REPLIED (follow-ups stop, you get told in the digest)
 *  2. No reply, follow-up due -> draft a reply in the SAME thread -> FOLLOWUP_PENDING_REVIEW
 *  3. Max follow-ups reached and still silent -> CLOSED
 * Follow-ups go through the same approval gate as first emails.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FollowUpAgent {

    private final JobRepository jobs;
    private final GmailService gmail;
    private final EmailDrafter drafter;
    private final AgentProperties props;

    public record Result(int replies, int followUpsDrafted, int closed) {}

    public Result run() {
        int replies = 0, drafted = 0, closed = 0;
        var cfg = props.followup();

        // also check rows waiting on your review: if HR replied meanwhile, don't nag them
        var active = jobs.findByStatusInOrderByUpdatedAtAsc(
                EnumSet.of(JobStatus.SENT, JobStatus.FOLLOWUP_PENDING_REVIEW, JobStatus.FOLLOWUP_APPROVED));

        for (Job job : active) {
            try {
                if (job.getGmailThreadId() != null && gmail.threadHasReply(job.getGmailThreadId())) {
                    if (job.getStatus() != JobStatus.SENT) {
                        gmail.deleteDraft(job.getGmailDraftId());   // drop the now-pointless follow-up draft
                        job.setGmailDraftId(null);
                    }
                    job.setRepliedAt(Instant.now());
                    job.moveTo(JobStatus.REPLIED);
                    jobs.save(job);
                    replies++;
                    continue;
                }
                if (job.getStatus() != JobStatus.SENT) continue;

                long daysSilent = Duration.between(job.getLastContactAt(), Instant.now()).toDays();
                int done = job.getFollowUpCount();

                if (done >= cfg.maxFollowups()) {
                    if (daysSilent >= cfg.closeAfterDays()) {
                        job.setNotes("No reply after %d follow-ups".formatted(done));
                        job.moveTo(JobStatus.CLOSED);
                        jobs.save(job);
                        closed++;
                    }
                    continue;
                }

                int dueAfter = done == 0 ? cfg.firstAfterDays() : cfg.secondAfterDays();
                if (daysSilent >= dueAfter) {
                    var email = drafter.followUp(job);
                    String subject = job.getEmailSubject().startsWith("Re:")
                            ? job.getEmailSubject() : "Re: " + job.getEmailSubject();
                    String draftId = gmail.createDraft(job.getHrEmail(), subject, email.body(), null,
                            job.getGmailThreadId(), job.getFirstMessageId());
                    job.setGmailDraftId(draftId);
                    job.setFollowUpBody(email.body());
                    job.moveTo(JobStatus.FOLLOWUP_PENDING_REVIEW);
                    jobs.save(job);
                    drafted++;
                }
            } catch (Exception e) {
                log.error("Follow-up check failed for job {}", job.getId(), e);
            }
        }
        var result = new Result(replies, drafted, closed);
        log.info("Follow-up done: {}", result);
        return result;
    }
}
