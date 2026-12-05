package dev.jobagent.sheet;

import com.google.api.services.sheets.v4.Sheets;
import com.google.api.services.sheets.v4.model.ClearValuesRequest;
import com.google.api.services.sheets.v4.model.ValueRange;
import dev.jobagent.config.AgentProperties;
import dev.jobagent.domain.Job;
import dev.jobagent.domain.JobRepository;
import dev.jobagent.domain.JobStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * MySQL is the source of truth; the Google Sheet is the view you work in.
 *  - push(): rewrites the sheet from the DB (the agents call this after every run)
 *  - pullApprovals(): reads the "Approved" column back (Y = approve, N = reject)
 * Export to Excel any time with File > Download > .xlsx.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SheetSync {

    static final List<Object> HEADER = List.of(
            "Job ID", "Role", "Company", "Location", "Work Type", "Experience", "Key Skills",
            "Source", "Job URL", "HR Name", "HR Email", "Contact", "Posted Date", "Match Score",
            "Match Reason", "Status", "Approved (Y/N)", "Email Subject", "Sent At", "Follow-ups",
            "Last Contact", "Replied At", "Job Description");
    private static final int COL_ID = 0, COL_APPROVED = 16;

    private final Sheets sheets;
    private final JobRepository jobs;
    private final AgentProperties props;

    public boolean enabled() {
        var id = props.google().spreadsheetId();
        return id != null && !id.isBlank();
    }

    public void push() {
        if (!enabled()) return;
        try {
            List<List<Object>> rows = new ArrayList<>();
            rows.add(HEADER);
            for (Job j : jobs.findAllByOrderByIdAsc()) rows.add(toRow(j));

            String sheet = props.google().sheetName();
            String id = props.google().spreadsheetId();
            sheets.spreadsheets().values().clear(id, sheet + "!A:Z", new ClearValuesRequest()).execute();
            sheets.spreadsheets().values()
                    .update(id, sheet + "!A1", new ValueRange().setValues(rows))
                    .setValueInputOption("RAW").execute();
            log.info("Sheet synced: {} jobs", rows.size() - 1);
        } catch (Exception e) {
            log.error("Sheet push failed", e);
        }
    }

    @Transactional
    public int pullApprovals() {
        if (!enabled()) return 0;
        int changed = 0;
        try {
            String range = props.google().sheetName() + "!A2:Q";
            List<List<Object>> values = sheets.spreadsheets().values()
                    .get(props.google().spreadsheetId(), range).execute().getValues();
            if (values == null) return 0;
            for (List<Object> row : values) {
                if (row.size() <= COL_APPROVED) continue;
                String flag = Objects.toString(row.get(COL_APPROVED), "").trim().toUpperCase();
                if (flag.isEmpty()) continue;
                long jobId = Long.parseLong(row.get(COL_ID).toString());
                Job job = jobs.findById(jobId).orElse(null);
                if (job == null || !job.getStatus().awaitingReview()) continue;
                applyDecision(job, flag.startsWith("Y"));
                changed++;
            }
        } catch (Exception e) {
            log.error("Sheet pull failed", e);
        }
        if (changed > 0) push();
        return changed;
    }

    /** Shared by the sheet and the review page. */
    public static void applyDecision(Job job, boolean approve) {
        if (job.getStatus() == JobStatus.PENDING_REVIEW) {
            job.moveTo(approve ? JobStatus.APPROVED : JobStatus.REJECTED);
        } else if (job.getStatus() == JobStatus.FOLLOWUP_PENDING_REVIEW) {
            job.moveTo(approve ? JobStatus.FOLLOWUP_APPROVED : JobStatus.REJECTED);
        }
    }

    private static List<Object> toRow(Job j) {
        String approved = switch (j.getStatus()) {
            case APPROVED, FOLLOWUP_APPROVED -> "Y";
            case REJECTED -> "N";
            default -> "";
        };
        return List.of(
                j.getId(), s(j.getRole()), s(j.getCompany()), s(j.getLocation()), s(j.getWorkType()),
                s(j.getExperience()), s(j.getKeySkills()), s(j.getSource()), s(j.getJobUrl()),
                s(j.getHrName()), s(j.getHrEmail()), s(j.getHrPhone()), s(j.getPostedDate()),
                j.getMatchScore() == null ? "" : j.getMatchScore(), s(j.getMatchReason()),
                j.getStatus().name(), approved, s(j.getEmailSubject()), s(j.getSentAt()),
                j.getFollowUpCount(), s(j.getLastContactAt()), s(j.getRepliedAt()),
                truncate(s(j.getJobDescription()), 45000));   // Sheets caps a cell at 50k chars
    }

    private static String s(Object o) { return o == null ? "" : o.toString(); }

    private static String truncate(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
