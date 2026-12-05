package dev.jobagent.prep;

import dev.jobagent.domain.Job;
import dev.jobagent.llm.Prompts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Asks the LLM to tailor the master resume to one JD, then VALIDATES the answer:
 *  - skills not in the master list are dropped (and stay in their master category)
 *  - role and project bullets must reference a real bullet id from the master resume
 *  - no role or project is ever silently removed from your history
 * so a tailored resume can never claim something you haven't done.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResumeTailor {

    private final ChatClient llm;
    private final Prompts prompts;
    private final MasterResume master;

    /** What the LLM returns. */
    public record Tailoring(
            String summary,
            List<String> skills,
            List<ItemChoice> roles,
            List<ItemChoice> projects
    ) {}

    /** A role or project, by id, with the chosen bullets in order. */
    public record ItemChoice(String id, List<BulletChoice> bullets) {}

    public record BulletChoice(String bulletId, String rewrittenText) {}

    /** What the template renders. */
    public record TailoredResume(
            MasterResume.Data base,
            String summary,
            List<MasterResume.SkillGroup> skillGroups,
            List<RenderedRole> roles,
            List<RenderedProject> projects
    ) {
        public List<String> topSkills() {
            return skillGroups.stream().flatMap(g -> g.skills().stream()).limit(12).toList();
        }
    }

    public record RenderedRole(MasterResume.Role role, List<String> bullets) {}

    public record RenderedProject(MasterResume.Project project, List<String> bullets) {}

    public TailoredResume tailor(Job job) {
        Tailoring t = llm.prompt()
                .system(prompts.get("tailor-resume"))
                .user("""
                        MASTER RESUME (JSON):
                        %s

                        TARGET ROLE: %s at %s
                        KEY SKILLS FROM JD: %s

                        JOB DESCRIPTION:
                        %s
                        """.formatted(master.getJson(), job.getRole(), job.getCompany(),
                        job.getKeySkills(), job.getJobDescription()))
                .call()
                .entity(Tailoring.class);
        return validate(t);
    }

    TailoredResume validate(Tailoring t) {
        var data = master.getData();

        String summary = t.summary() == null || t.summary().isBlank() ? data.summary() : t.summary();
        List<MasterResume.SkillGroup> skillGroups = groupSkills(t.skills());

        // roles: chosen bullets for the roles the LLM picked; untouched roles keep their first 3 bullets
        List<RenderedRole> roles = pick(data.experience(), t.roles(), MasterResume.Role::id,
                MasterResume.Role::bullets, 3).entrySet().stream()
                .map(e -> new RenderedRole(e.getKey(), e.getValue())).toList();

        // projects: same rules; untouched projects keep all their bullets
        List<RenderedProject> projects = data.projects() == null ? List.of()
                : pick(data.projects(), t.projects(), MasterResume.Project::id,
                MasterResume.Project::bullets, Integer.MAX_VALUE).entrySet().stream()
                .map(e -> new RenderedProject(e.getKey(), e.getValue())).toList();

        return new TailoredResume(data, summary, skillGroups, roles, projects);
    }

    /**
     * Keeps each skill in its master category, drops anything not in the master list,
     * orders skills inside a category by the LLM's relevance order, and drops empty categories.
     */
    private List<MasterResume.SkillGroup> groupSkills(List<String> chosen) {
        var groups = master.getData().skillGroups();
        if (chosen == null || chosen.isEmpty()) return groups;

        Map<String, Integer> rank = new HashMap<>();
        for (String s : chosen) {
            if (!master.hasSkill(s)) {
                log.warn("Dropped invented skill '{}'", s);
                continue;
            }
            rank.putIfAbsent(s.toLowerCase(), rank.size());
        }
        List<MasterResume.SkillGroup> out = new ArrayList<>();
        for (var g : groups) {
            List<String> kept = g.skills().stream()
                    .filter(s -> rank.containsKey(s.toLowerCase()))
                    .sorted(Comparator.comparingInt(s -> rank.get(s.toLowerCase())))
                    .toList();
            if (!kept.isEmpty()) out.add(new MasterResume.SkillGroup(g.category(), kept));
        }
        return out.isEmpty() ? groups : out;
    }

    /**
     * Shared validation for roles and projects. Returns items in MASTER order (chronology is
     * never reshuffled) mapped to the bullets to render.
     */
    private <T> Map<T, List<String>> pick(List<T> masterItems, List<ItemChoice> choices,
                                          Function<T, String> idOf,
                                          Function<T, List<MasterResume.Bullet>> bulletsOf,
                                          int defaultBullets) {
        Map<String, ItemChoice> chosenById = choices == null ? Map.of()
                : choices.stream().filter(c -> c.id() != null)
                .collect(Collectors.toMap(ItemChoice::id, c -> c, (a, b) -> a));

        Map<T, List<String>> out = new java.util.LinkedHashMap<>();
        for (T item : masterItems) {
            List<MasterResume.Bullet> all = bulletsOf.apply(item);
            ItemChoice choice = chosenById.get(idOf.apply(item));
            List<String> bullets = new ArrayList<>();
            if (choice != null && choice.bullets() != null) {
                Map<String, MasterResume.Bullet> byId = all.stream()
                        .collect(Collectors.toMap(MasterResume.Bullet::id, b -> b));
                Set<String> used = new HashSet<>();
                for (BulletChoice bc : choice.bullets()) {
                    var original = byId.get(bc.bulletId());
                    if (original == null || !used.add(bc.bulletId())) continue;
                    bullets.add(bc.rewrittenText() == null || bc.rewrittenText().isBlank()
                            ? original.text() : bc.rewrittenText());
                }
            }
            if (bullets.isEmpty()) {
                bullets = all.stream().limit(defaultBullets).map(MasterResume.Bullet::text).toList();
            }
            out.put(item, bullets);
        }
        return out;
    }
}
