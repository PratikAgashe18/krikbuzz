package com.krikbuzz.live.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sliding 60-second calls-per-minute budget manager that reserves capacity for
 * interactive requests (moderation and Ask the Match) so background commentary
 * cannot starve them.
 */
public class LlmBudgetManager {

    private static final long WINDOW_MS = 60_000L;
    private static final Logger log = LoggerFactory.getLogger(LlmBudgetManager.class);

    private final int rpmLimit;
    private final int reservedInteractive;
    private final Clock clock;
    private final Deque<Long> callTimestampsMs = new ArrayDeque<>();
    private final AtomicLong backgroundExhaustedCount = new AtomicLong(0);
    private final AtomicLong interactiveExhaustedCount = new AtomicLong(0);

    public LlmBudgetManager(int rpmLimit, int reservedInteractive) {
        this(rpmLimit, reservedInteractive, Clock.systemUTC());
    }

    public LlmBudgetManager(int rpmLimit, int reservedInteractive, Clock clock) {
        this.rpmLimit = Math.max(0, rpmLimit);
        this.reservedInteractive = Math.max(0, Math.min(reservedInteractive, this.rpmLimit));
        this.clock = clock;
    }

    public synchronized boolean tryAcquire(LlmPriority priority) {
        long now = clock.millis();
        pruneExpired(now);

        int cap = priority == LlmPriority.INTERACTIVE
                ? rpmLimit
                : Math.max(0, rpmLimit - reservedInteractive);

        if (callTimestampsMs.size() >= cap) {
            if (priority == LlmPriority.BACKGROUND) {
                long count = backgroundExhaustedCount.incrementAndGet();
                log.warn("LLM background RPM budget exhausted (used={}/{}, totalLimit={}, reserved={}, fallbackCount={})",
                        callTimestampsMs.size(), cap, rpmLimit, reservedInteractive, count);
            } else {
                long count = interactiveExhaustedCount.incrementAndGet();
                log.warn("LLM interactive RPM budget exhausted (used={}/{}, fallbackCount={})",
                        callTimestampsMs.size(), cap, count);
            }
            return false;
        }

        callTimestampsMs.addLast(now);
        return true;
    }

    public synchronized int currentWindowUsage() {
        pruneExpired(clock.millis());
        return callTimestampsMs.size();
    }

    public long getBackgroundExhaustedCount() {
        return backgroundExhaustedCount.get();
    }

    public long getInteractiveExhaustedCount() {
        return interactiveExhaustedCount.get();
    }

    private void pruneExpired(long nowMs) {
        long cutoff = nowMs - WINDOW_MS;
        while (!callTimestampsMs.isEmpty() && callTimestampsMs.peekFirst() <= cutoff) {
            callTimestampsMs.pollFirst();
        }
    }
}
