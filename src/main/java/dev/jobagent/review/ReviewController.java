package dev.jobagent.review;

import dev.jobagent.domain.Job;
import dev.jobagent.domain.JobRepository;
import dev.jobagent.domain.JobStatus;
import dev.jobagent.sheet.SheetSync;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

/** The approval gate: a simple page listing every draft and follow-up waiting on you. */
@Controller
@RequiredArgsConstructor
public class ReviewController {

    private final JobRepository jobs;
    private final SheetSync sheet;

    @GetMapping("/review")
    public String review(Model model) {
        List<Job> items = new ArrayList<>(jobs.findByStatusOrderByMatchScoreDesc(JobStatus.FOLLOWUP_PENDING_REVIEW));
        items.addAll(jobs.findByStatusOrderByMatchScoreDesc(JobStatus.PENDING_REVIEW));
        model.addAttribute("items", items);
        model.addAttribute("approvedCount",
                jobs.findByStatusInOrderByUpdatedAtAsc(List.of(JobStatus.APPROVED, JobStatus.FOLLOWUP_APPROVED)).size());
        return "review";
    }

    @PostMapping("/review/{id}/approve")
    @Transactional
    public String approve(@PathVariable Long id) {
        decide(id, true);
        return "redirect:/review";
    }

    @PostMapping("/review/{id}/reject")
    @Transactional
    public String reject(@PathVariable Long id) {
        decide(id, false);
        return "redirect:/review";
    }

    @PostMapping("/review/approve-all")
    @Transactional
    public String approveAll() {
        jobs.findByStatusInOrderByUpdatedAtAsc(List.of(JobStatus.PENDING_REVIEW, JobStatus.FOLLOWUP_PENDING_REVIEW))
                .forEach(j -> SheetSync.applyDecision(j, true));
        sheet.push();
        return "redirect:/review";
    }

    @GetMapping("/review/{id}/resume.pdf")
    public ResponseEntity<FileSystemResource> resume(@PathVariable Long id) {
        Job job = jobs.findById(id).orElseThrow();
        if (job.getResumePath() == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .body(new FileSystemResource(job.getResumePath()));
    }

    private void decide(Long id, boolean approve) {
        Job job = jobs.findById(id).orElseThrow();
        if (job.getStatus().awaitingReview()) {
            SheetSync.applyDecision(job, approve);
            jobs.save(job);
            sheet.push();
        }
    }
}
