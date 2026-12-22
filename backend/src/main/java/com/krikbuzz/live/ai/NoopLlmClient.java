package com.krikbuzz.live.ai;

import java.time.Duration;

public final class NoopLlmClient implements LlmClient {

    @Override
    public boolean isEnabled() {
        return false;
    }

    @Override
    public String providerName() {
        return "none";
    }

    @Override
    public String complete(String systemPrompt, String userPrompt, LlmPriority priority, Duration timeout) {
        throw new LlmException(LlmException.Reason.DISABLED, "LLM provider is not configured");
    }
}
