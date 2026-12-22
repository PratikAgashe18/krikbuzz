package com.krikbuzz.live.realtime;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "krikbuzz.realtime")
public record RealtimeProperties(
        boolean redisListenerEnabled,
        int sendTimeLimitMs,
        int sendBufferSizeBytes,
        int replayBatchSize,
        long reconcileIntervalMs
) {
    public RealtimeProperties {
        if (sendTimeLimitMs <= 0) {
            sendTimeLimitMs = 2000;
        }
        if (sendBufferSizeBytes <= 0) {
            sendBufferSizeBytes = 131_072;
        }
        if (replayBatchSize <= 0) {
            replayBatchSize = 200;
        }
        if (reconcileIntervalMs <= 0) {
            reconcileIntervalMs = 3000L;
        }
    }
}
