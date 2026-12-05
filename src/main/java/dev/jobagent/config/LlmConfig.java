package dev.jobagent.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Note: don't declare a singleton RestClient.Builder bean here. Spring Boot's own builder is
 * prototype-scoped; a shared one would leak JSearch's RapidAPI headers into the LLM client.
 */
@Configuration
public class LlmConfig {

    @Bean
    ChatClient chatClient(ChatClient.Builder builder) {
        return builder.build();
    }
}
