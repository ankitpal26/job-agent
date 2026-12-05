package dev.jobagent.review;

import dev.jobagent.config.AgentProperties;
import dev.jobagent.domain.Job;
import dev.jobagent.domain.JobRepository;
import dev.jobagent.domain.JobStatus;
import dev.jobagent.gmail.GmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;

/**
 * AGENT 3b — Sender. The ONLY component that sends to a recruiter, and it only touches
 * rows you approved (APPROVED / FOLLOWUP_APPROVED). It sends the Gmail draft as it is now,
 * so edits you made in Gmail go out. Deleting a draft in Gmail = don't send.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SendAgent {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final JobRepository jobs;
    private final GmailService gmail;
    private final AgentProperties props;

    public record Result(int sent, int skippedMissingDraft, int deferredByCap, boolean dryRun) {}

    public Result run() {
        boolean dryRun = props.send().dryRun();
        Instant startOfDay = LocalDate.now(IST).atStartOfDay(IST).toInstant();
        long sentToday = jobs.countContactsSince(startOfDay);
        int cap = props.send().dailyCap();
        int sent = 0, missing = 0, deferred = 0;

        var queue = jobs.findByStatusInOrderByUpdatedAtAsc(
                EnumSet.of(JobStatus.FOLLOWUP_APPROVED, JobStatus.APPROVED)); // follow-ups first: they're time-sensitive
        for (Job job : queue) {
            if (sentToday + sent >= cap) {
                deferred++;
                continue;
            }
            try {
                if (!gmail.draftExists(job.getGmailDraftId())) {
                    // you deleted it in Gmail -> treat as rejected
                    job.setNotes("Draft deleted in Gmail; not sent");
                    job.moveTo(JobStatus.REJECTED);
                    jobs.save(job);
                    missing++;
                    continue;
                }
                if (dryRun) {
                    log.info("[DRY RUN] would send draft {} to {} ({} @ {})",
                            job.getGmailDraftId(), job.getHrEmail(), job.getRole(), job.getCompany());
                    continue;
                }
                var info = gmail.sendDraft(job.getGmailDraftId());
                Instant now = Instant.now();
                if (job.getStatus() == JobStatus.APPROVED) {
                    job.setGmailThreadId(info.threadId());
                    job.setFirstMessageId(info.rfcMessageId());
                    job.setSentAt(now);
                } else {
                    job.setFollowUpCount(job.getFollowUpCount() + 1);
                }
                job.setLastContactAt(now);
                job.setGmailDraftId(null);
                job.moveTo(JobStatus.SENT);
                jobs.save(job);
                sent++;
                log.info("Sent to {} for {} @ {}", job.getHrEmail(), job.getRole(), job.getCompany());
            } catch (Exception e) {
                job.setNotes("Send failed: " + e.getMessage());
                jobs.save(job);
                log.error("Send failed for job {}", job.getId(), e);
            }
        }
        var result = new Result(sent, missing, deferred, dryRun);
        log.info("Sender done: {}", result);
        return result;
    }
}
