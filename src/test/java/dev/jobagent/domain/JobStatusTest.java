package dev.jobagent.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobStatusTest {

    @Test
    void happyPathToReply() {
        Job job = new Job();
        job.moveTo(JobStatus.PENDING_REVIEW);
        job.moveTo(JobStatus.APPROVED);
        job.moveTo(JobStatus.SENT);
        job.moveTo(JobStatus.FOLLOWUP_PENDING_REVIEW);
        job.moveTo(JobStatus.FOLLOWUP_APPROVED);
        job.moveTo(JobStatus.SENT);
        job.moveTo(JobStatus.REPLIED);
        assertThat(job.getStatus()).isEqualTo(JobStatus.REPLIED);
    }

    @Test
    void cannotSendWithoutApproval() {
        Job job = new Job();
        job.moveTo(JobStatus.PENDING_REVIEW);
        assertThatThrownBy(() -> job.moveTo(JobStatus.SENT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void terminalStatesAreTerminal() {
        for (JobStatus s : new JobStatus[]{JobStatus.REPLIED, JobStatus.REJECTED, JobStatus.SKIPPED}) {
            for (JobStatus next : JobStatus.values()) {
                assertThat(s.canMoveTo(next)).as("%s -> %s", s, next).isFalse();
            }
        }
    }

    @Test
    void dedupeKeyIgnoresCaseAndPunctuation() {
        assertThat(Job.dedupeKey("Acme Corp.", "Java Developer (Backend)", "Pune"))
                .isEqualTo(Job.dedupeKey("acme corp", "java developer backend", "PUNE"));
    }
}
