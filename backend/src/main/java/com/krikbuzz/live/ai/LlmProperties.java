package com.krikbuzz.live.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "krikbuzz.llm")
public record LlmProperties(
        String provider,
        String model,
        String apiKey,
        String baseUrl,
        long timeoutMs,
        long moderationTimeoutMs,
        int rpmLimit,
        int reservedInteractive,
        int dailyLimit,
        int reservedDailyInteractive
) {
    public LlmProperties(
            String provider,
            String model,
            String apiKey,
            String baseUrl,
            long timeoutMs,
            long moderationTimeoutMs,
            int rpmLimit,
            int reservedInteractive
    ) {
        this(provider, model, apiKey, baseUrl, timeoutMs, moderationTimeoutMs,
                rpmLimit, reservedInteractive, 1000, 200);
    }

    public LlmProperties {
        if (provider == null || provider.isBlank()) {
            provider = "none";
        }
        if (model == null || model.isBlank()) {
            model = "gemini-3.5-flash-lite";
        }
        if (timeoutMs <= 0) {
            timeoutMs = 4000L;
        }
        if (moderationTimeoutMs <= 0) {
            moderationTimeoutMs = 4000L;
        }
        if (rpmLimit < 0) {
            rpmLimit = 0;
        }
        if (reservedInteractive < 0) {
            reservedInteractive = 0;
        }
        if (dailyLimit < 0) {
            dailyLimit = 0;
        }
        if (reservedDailyInteractive < 0) {
            reservedDailyInteractive = 0;
        }
    }

    @Override
    public String toString() {
        return "LlmProperties{provider='" + provider + "', model='" + model
                + "', apiKey=[REDACTED], timeoutMs=" + timeoutMs
                + ", moderationTimeoutMs=" + moderationTimeoutMs
                + ", rpmLimit=" + rpmLimit + ", reservedInteractive=" + reservedInteractive
                + ", dailyLimit=" + dailyLimit + ", reservedDailyInteractive=" + reservedDailyInteractive + "}";
    }
}
