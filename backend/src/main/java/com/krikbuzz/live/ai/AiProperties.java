package com.krikbuzz.live.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "krikbuzz.ai")
public record AiProperties(
        boolean asyncEnabled,
        int commentaryQueueCapacity,
        int summaryQueueCapacity,
        int askRateLimitMax,
        long askRateLimitWindowMs
) {
    public AiProperties {
        if (commentaryQueueCapacity <= 0) {
            commentaryQueueCapacity = 128;
        }
        if (summaryQueueCapacity <= 0) {
            summaryQueueCapacity = 32;
        }
        if (askRateLimitMax <= 0) {
            askRateLimitMax = 5;
        }
        if (askRateLimitWindowMs <= 0) {
            askRateLimitWindowMs = 60_000L;
        }
    }
}
