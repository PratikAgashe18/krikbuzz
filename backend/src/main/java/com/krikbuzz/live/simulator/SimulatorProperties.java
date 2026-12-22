package com.krikbuzz.live.simulator;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "krikbuzz.simulator")
public record SimulatorProperties(
        boolean enabled,
        int retainDemoRuns,
        long intervalMs,
        long lockTtlMs,
        int demoOversLimit
) {
    public static final long MAX_INTERVAL_MS = 3000L;
    public static final long MIN_INTERVAL_MS = 100L;

    public SimulatorProperties {
        if (retainDemoRuns < 1) {
            retainDemoRuns = 20;
        }
        if (intervalMs <= 0) {
            intervalMs = 2500L;
        }
        if (intervalMs > MAX_INTERVAL_MS) {
            throw new IllegalStateException("krikbuzz.simulator.interval-ms must not exceed " + MAX_INTERVAL_MS + " ms");
        }
        if (intervalMs < MIN_INTERVAL_MS) {
            intervalMs = MIN_INTERVAL_MS;
        }
        if (lockTtlMs < 2000L) {
            lockTtlMs = 8000L;
        }
        if (demoOversLimit < 1) {
            demoOversLimit = 20;
        }
    }
}
