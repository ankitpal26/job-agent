package dev.jobagent.llm;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads prompts from src/main/resources/prompts/*.md and fills {{placeholders}}.
 * Keeping prompts in files means you tune them without recompiling logic.
 */
@Component
public class Prompts {

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public String get(String name, Map<String, ?> vars) {
        String text = cache.computeIfAbsent(name, this::load);
        for (var e : vars.entrySet()) {
            text = text.replace("{{" + e.getKey() + "}}", String.valueOf(e.getValue()));
        }
        return text;
    }

    public String get(String name) {
        return get(name, Map.of());
    }

    private String load(String name) {
        try {
            return new ClassPathResource("prompts/" + name + ".md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
