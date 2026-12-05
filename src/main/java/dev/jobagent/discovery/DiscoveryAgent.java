package dev.jobagent.discovery;

import dev.jobagent.config.AgentProperties;
import dev.jobagent.domain.Job;
import dev.jobagent.domain.JobRepository;
import dev.jobagent.domain.JobStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * AGENT 1 — Discovery.
 * Pulls from every enabled source, de-duplicates, enriches each new listing with the LLM,
 * and routes it: SKIPPED (poor fit) / PORTAL_ONLY (no HR email) / NEW (ready for Prep).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DiscoveryAgent {

    private final List<JobSource> sources;
    private final JdAnalyzer analyzer;
    private final JobRepository jobs;
    private final AgentProperties props;

    public record Result(int fetched, int duplicates, int added, int skipped, int portalOnly, int failed) {}

    public Result run() {
        int fetched = 0, dupes = 0, added = 0, skipped = 0, portal = 0, failed = 0;
        Set<String> seenThisRun = new HashSet<>();

        for (JobSource source : sources) {
            if (!source.enabled()) continue;
            List<RawJob> raw;
            try {
                raw = source.fetch();
            } catch (Exception e) {
                log.error("Source {} failed", source.name(), e);
                continue;
            }
            for (RawJob r : raw) {
                fetched++;
                String key = Job.dedupeKey(r.company(), r.role(), r.location());
                if (!seenThisRun.add(key) || jobs.existsByDedupeKey(key)) {
                    dupes++;
                    continue;
                }
                try {
                    Job job = enrich(r, key);
                    jobs.save(job);
                    added++;
                    switch (job.getStatus()) {
                        case SKIPPED -> skipped++;
                        case PORTAL_ONLY -> portal++;
                        default -> { }
                    }
                } catch (Exception e) {
                    failed++;
                    log.warn("Could not analyse '{}' at {}: {}", r.role(), r.company(), e.getMessage());
                }
            }
        }
        var result = new Result(fetched, dupes, added, skipped, portal, failed);
        log.info("Discovery done: {}", result);
        return result;
    }

    private Job enrich(RawJob r, String key) {
        var a = analyzer.analyze(r);

        Job j = new Job();
        j.setDedupeKey(key);
        j.setExternalId(r.externalId());
        j.setSource(r.source());
        j.setRole(r.role());
        j.setCompany(r.company());
        j.setLocation(r.location());
        j.setJobDescription(r.description());
        j.setJobUrl(r.url());
        j.setPostedDate(r.postedDate());
        j.setWorkType(a.workType());
        j.setExperience(a.experience());
        j.setKeySkills(a.keySkills() == null ? null : String.join(", ", a.keySkills()));
        j.setHrName(a.hrName());
        j.setHrEmail(a.hrEmail());
        j.setHrPhone(a.hrPhone());
        j.setMatchScore(a.matchScore());
        j.setMatchReason(a.matchReason());

        // route
        if (a.matchScore() < props.discovery().minMatchScore()) {
            j.moveTo(JobStatus.SKIPPED);
        } else if (a.hrEmail() == null) {
            j.moveTo(JobStatus.PORTAL_ONLY);
        }
        // else stays NEW -> Prep agent picks it up
        return j;
    }
}
