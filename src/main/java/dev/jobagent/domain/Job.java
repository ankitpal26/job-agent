package dev.jobagent.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "jobs", uniqueConstraints = @UniqueConstraint(name = "uk_dedupe", columnNames = "dedupeKey"))
@Getter
@Setter
@NoArgsConstructor
public class Job {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** lower(company)|lower(role)|city — stops the same opening coming in twice from two sources. */
    @Column(nullable = false, length = 400)
    private String dedupeKey;

    private String externalId;
    private String source;            // JSEARCH, LINKEDIN_ALERT, NAUKRI_ALERT ...
    private String role;
    private String company;
    private String location;
    private String workType;          // REMOTE | HYBRID | ONSITE | UNKNOWN
    private String experience;
    @Column(length = 1000)
    private String keySkills;
    @Lob
    @Column(columnDefinition = "MEDIUMTEXT")
    private String jobDescription;
    @Column(length = 1000)
    private String jobUrl;
    private LocalDate postedDate;

    private String hrName;
    private String hrEmail;
    private String hrPhone;

    private Integer matchScore;
    @Column(length = 1000)
    private String matchReason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private JobStatus status = JobStatus.NEW;

    // --- outreach artefacts ---
    private String resumePath;
    private String emailSubject;
    @Lob
    @Column(columnDefinition = "TEXT")
    private String emailBody;
    @Lob
    @Column(columnDefinition = "TEXT")
    private String followUpBody;      // latest follow-up draft text, shown on the review page
    private String gmailDraftId;
    private String gmailThreadId;
    private String firstMessageId;    // RFC 822 Message-ID, used for In-Reply-To on follow-ups

    private int followUpCount;
    private Instant sentAt;
    private Instant lastContactAt;
    private Instant repliedAt;

    @Column(length = 1000)
    private String notes;

    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    public void moveTo(JobStatus next) {
        if (!status.canMoveTo(next)) {
            throw new IllegalStateException("Job %d: illegal transition %s -> %s".formatted(id, status, next));
        }
        this.status = next;
        this.updatedAt = Instant.now();
    }

    public static String dedupeKey(String company, String role, String location) {
        return (norm(company) + "|" + norm(role) + "|" + norm(location));
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }
}
