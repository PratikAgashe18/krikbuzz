package com.krikbuzz.live.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;

@Configuration
@EnableConfigurationProperties(LlmProperties.class)
public class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    @Bean
    public LlmBudgetManager llmBudgetManager(
            LlmProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider
    ) {
        return new LlmBudgetManager(
                properties.rpmLimit(),
                properties.reservedInteractive(),
                properties.dailyLimit(),
                properties.reservedDailyInteractive(),
                Clock.systemUTC(),
                redisTemplateProvider.getIfAvailable()
        );
    }

    @Bean
    public LlmClient llmClient(LlmProperties properties, LlmBudgetManager budgetManager, ObjectMapper objectMapper) {
        String provider = properties.provider().trim().toLowerCase(Locale.ROOT);
        if (properties.apiKey() == null || properties.apiKey().isBlank() || "none".equals(provider)) {
            log.info("LLM client disabled (provider='{}', fallback templates/blocklist active)", provider);
            return new NoopLlmClient();
        }

        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(Math.min(3000L, Math.max(500L, properties.moderationTimeoutMs()))))
                .build();

        return switch (provider) {
            case "gemini" -> {
                log.info("Configured GeminiLlmClient (model='{}', rpmLimit={}, reservedInteractive={}, dailyLimit={}, reservedDailyInteractive={})",
                        properties.model(), properties.rpmLimit(), properties.reservedInteractive(),
                        properties.dailyLimit(), properties.reservedDailyInteractive());
                yield new GeminiLlmClient(httpClient, objectMapper, budgetManager,
                        properties.baseUrl(), properties.model(), properties.apiKey());
            }
            case "groq" -> {
                log.info("Configured GroqLlmClient (model='{}', rpmLimit={}, reservedInteractive={}, dailyLimit={}, reservedDailyInteractive={})",
                        properties.model(), properties.rpmLimit(), properties.reservedInteractive(),
                        properties.dailyLimit(), properties.reservedDailyInteractive());
                yield new GroqLlmClient(httpClient, objectMapper, budgetManager,
                        properties.baseUrl(), properties.model(), properties.apiKey());
            }
            default -> {
                log.warn("Unknown LLM provider '{}'; falling back to NoopLlmClient", provider);
                yield new NoopLlmClient();
            }
        };
    }
}
