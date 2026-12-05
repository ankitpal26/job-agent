package dev.jobagent.prep;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.jobagent.config.AgentProperties;
import lombok.Getter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Your complete, true career history (master-resume.json). The tailoring step may only
 * SELECT, REORDER and REPHRASE from this — never add to it.
 */
@Component
@Getter
public class MasterResume {

    public record Data(
            String name, String title, String email, String phone, String location,
            String linkedin, String github,
            String summary,
            List<SkillGroup> skillGroups,
            List<Role> experience,
            List<Project> projects,
            List<Education> education,
            List<String> achievements
    ) {}

    /** One line of the Technical Skills section, e.g. "Frameworks: Spring Boot, Hibernate". */
    public record SkillGroup(String category, List<String> skills) {}

    public record Role(String id, String company, String title, String start, String end,
                       String location, List<Bullet> bullets) {}

    public record Bullet(String id, String text) {}

    public record Project(String id, String name, String technologies, List<Bullet> bullets) {}

    public record Education(String degree, String institute, String year) {}

    private final Data data;
    private final String json;
    private final List<String> allSkills;
    private final Set<String> skillSetLower;

    public MasterResume(AgentProperties props, ObjectMapper mapper) throws IOException {
        try (var in = props.candidate().masterResume().getInputStream()) {
            this.json = new String(in.readAllBytes());
        }
        this.data = mapper.readValue(json, Data.class);
        this.allSkills = data.skillGroups().stream().flatMap(g -> g.skills().stream()).toList();
        this.skillSetLower = allSkills.stream().map(String::toLowerCase).collect(Collectors.toSet());
    }

    /** Short profile used for match scoring (cheaper than sending the whole resume). */
    public String profileSummary() {
        String roles = data.experience().stream()
                .map(r -> "%s at %s (%s - %s)".formatted(r.title(), r.company(), r.start(), r.end()))
                .collect(Collectors.joining("; "));
        return """
                Title: %s
                Summary: %s
                Skills: %s
                Experience: %s
                """.formatted(data.title(), data.summary(), String.join(", ", allSkills), roles);
    }

    public boolean hasSkill(String skill) {
        return skill != null && skillSetLower.contains(skill.toLowerCase());
    }
}
