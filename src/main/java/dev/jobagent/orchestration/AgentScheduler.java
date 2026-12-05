package dev.jobagent.orchestration;

import dev.jobagent.discovery.DiscoveryAgent;
import dev.jobagent.followup.FollowUpAgent;
import dev.jobagent.prep.PrepAgent;
import dev.jobagent.review.DigestService;
import dev.jobagent.review.SendAgent;
import dev.jobagent.sheet.SheetSync;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The orchestrator. Daily rhythm (IST):
 *   07:30 follow-up check (replies first, so nobody gets nagged after replying)
 *   08:00 discovery  -> 08:30 prep  -> 09:00 digest to you
 *   10:00-18:00 every 30 min on weekdays: send whatever you've approved
 *   every 15 min: pull Approved Y/N from the sheet
 * Plus POST /api/agents/{name}/run to trigger any step by hand.
 * One lock so two agents never work the same rows at once.
 */
@Slf4j
@RestController
@RequestMapping("/api/agents")
@RequiredArgsConstructor
public class AgentScheduler {

    private static final String IST = "Asia/Kolkata";

    private final DiscoveryAgent discovery;
    private final PrepAgent prep;
    private final DigestService digest;
    private final SendAgent sender;
    private final FollowUpAgent followUp;
    private final SheetSync sheet;
    private final ReentrantLock lock = new ReentrantLock();

    @Scheduled(cron = "${agent.schedule.followup-check}", zone = IST)
    public void scheduledFollowUp() { runSafely("followup"); }

    @Scheduled(cron = "${agent.schedule.discovery}", zone = IST)
    public void scheduledDiscovery() { runSafely("discovery"); }

    @Scheduled(cron = "${agent.schedule.prep}", zone = IST)
    public void scheduledPrep() { runSafely("prep"); }

    @Scheduled(cron = "${agent.schedule.digest}", zone = IST)
    public void scheduledDigest() { runSafely("digest"); }

    @Scheduled(cron = "${agent.schedule.sender}", zone = IST)
    public void scheduledSend() { runSafely("send"); }

    @Scheduled(cron = "${agent.schedule.sheet-pull}", zone = IST)
    public void scheduledSheetPull() { runSafely("sheet-pull"); }

    @PostMapping("/{name}/run")
    public ResponseEntity<Object> runNow(@PathVariable String name) {
        return ResponseEntity.ok(runSafely(name));
    }

    private Object runSafely(String name) {
        if (!lock.tryLock()) {
            log.info("Skipping {}: another agent is running", name);
            return "busy";
        }
        try {
            Object result = execute(name);
            if (!"sheet-pull".equals(name)) {
                sheet.push();
            }
            return result;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("Agent {} failed", name, e);
            return "failed: " + e.getMessage();
        } finally {
            lock.unlock();
        }
    }

    private Object execute(String name) throws Exception {
        switch (name) {
            case "discovery":
                return discovery.run();
            case "prep":
                return prep.run();
            case "digest":
                digest.send();
                return "digest sent";
            case "send":
                return sender.run();
            case "followup":
                return followUp.run();
            case "sheet-pull":
                return sheet.pullApprovals() + " decisions pulled";
            case "pipeline": {
                // the whole morning in one go
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("followup", followUp.run());
                out.put("discovery", discovery.run());
                out.put("prep", prep.run());
                digest.send();
                out.put("digest", "sent");
                return out;
            }
            default:
                throw new IllegalArgumentException("Unknown agent: " + name);
        }
    }
}
