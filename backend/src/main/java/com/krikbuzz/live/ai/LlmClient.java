package com.krikbuzz.live.ai;

import java.time.Duration;

public interface LlmClient {

    boolean isEnabled();

    String providerName();

    /**
     * Generates text from a system instruction and user data payload under the given priority
     * and timeout budget. Throws {@link LlmException} if disabled, rate-budgeted, timed out,
     * or if the provider fails.
     */
    String complete(String systemPrompt, String userPrompt, LlmPriority priority, Duration timeout);
}
