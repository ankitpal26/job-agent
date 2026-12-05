package dev.jobagent.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The state machine that drives every agent. Each agent only picks up rows in the
 * status it owns and moves them forward; illegal jumps throw.
 *
 *   NEW ──► PENDING_REVIEW ──► APPROVED ──► SENT ──► FOLLOWUP_PENDING_REVIEW ──► FOLLOWUP_APPROVED ──► SENT ...
 *    │            │                           │                │
 *    ├► SKIPPED   └► REJECTED                 ├► REPLIED       └► REJECTED (stops follow-ups)
 *    └► PORTAL_ONLY (no HR email: apply via link)              └► CLOSED
 */
public enum JobStatus {
    NEW,
    SKIPPED,
    PORTAL_ONLY,
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    SENT,
    FOLLOWUP_PENDING_REVIEW,
    FOLLOWUP_APPROVED,
    REPLIED,
    CLOSED;

    private static final Map<JobStatus, Set<JobStatus>> ALLOWED = Map.ofEntries(
            Map.entry(NEW, EnumSet.of(SKIPPED, PORTAL_ONLY, PENDING_REVIEW)),
            Map.entry(SKIPPED, EnumSet.noneOf(JobStatus.class)),
            Map.entry(PORTAL_ONLY, EnumSet.of(CLOSED)),
            Map.entry(PENDING_REVIEW, EnumSet.of(APPROVED, REJECTED)),
            Map.entry(APPROVED, EnumSet.of(SENT, REJECTED)),                 // REJECTED if you deleted the draft
            Map.entry(REJECTED, EnumSet.noneOf(JobStatus.class)),
            Map.entry(SENT, EnumSet.of(FOLLOWUP_PENDING_REVIEW, REPLIED, CLOSED)),
            Map.entry(FOLLOWUP_PENDING_REVIEW, EnumSet.of(FOLLOWUP_APPROVED, REJECTED, REPLIED)),
            Map.entry(FOLLOWUP_APPROVED, EnumSet.of(SENT, REPLIED, REJECTED)),
            Map.entry(REPLIED, EnumSet.noneOf(JobStatus.class)),
            Map.entry(CLOSED, EnumSet.noneOf(JobStatus.class))
    );

    public boolean canMoveTo(JobStatus next) {
        return ALLOWED.get(this).contains(next);
    }

    public boolean awaitingReview() {
        return this == PENDING_REVIEW || this == FOLLOWUP_PENDING_REVIEW;
    }
}
