package com.krikbuzz.live.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sliding 60-second RPM budget AND UTC daily call cap that both reserve capacity for
 * interactive requests (moderation and Ask the Match) so background commentary cannot starve them.
 */
public class LlmBudgetManager {

    private static final long WINDOW_MS = 60_000L;
    private static final Logger log = LoggerFactory.getLogger(LlmBudgetManager.class);

    private final int rpmLimit;
    private final int reservedInteractive;
    private final int dailyLimit;
    private final int reservedDailyInteractive;
    private final Clock clock;
    private final Deque<Long> callTimestampsMs = new ArrayDeque<>();
    private LocalDate currentUtcDay;
    private int dailyUsage = 0;
    private final AtomicLong backgroundExhaustedCount = new AtomicLong(0);
    private final AtomicLong interactiveExhaustedCount = new AtomicLong(0);

    public LlmBudgetManager(int rpmLimit, int reservedInteractive) {
        this(rpmLimit, reservedInteractive, 0, 0, Clock.systemUTC());
    }

    public LlmBudgetManager(int rpmLimit, int reservedInteractive, Clock clock) {
        this(rpmLimit, reservedInteractive, 0, 0, clock);
    }

    public LlmBudgetManager(int rpmLimit, int reservedInteractive, int dailyLimit, int reservedDailyInteractive) {
        this(rpmLimit, reservedInteractive, dailyLimit, reservedDailyInteractive, Clock.systemUTC());
    }

    public LlmBudgetManager(
            int rpmLimit,
            int reservedInteractive,
            int dailyLimit,
            int reservedDailyInteractive,
            Clock clock
    ) {
        this.rpmLimit = Math.max(0, rpmLimit);
        this.reservedInteractive = Math.max(0, Math.min(reservedInteractive, this.rpmLimit));
        this.dailyLimit = Math.max(0, dailyLimit);
        this.reservedDailyInteractive = Math.max(0, Math.min(reservedDailyInteractive, this.dailyLimit));
        this.clock = clock;
        this.currentUtcDay = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    public synchronized boolean tryAcquire(LlmPriority priority) {
        long now = clock.millis();
        pruneExpired(now);
        rolloverDayIfNeeded();

        if (dailyLimit > 0) {
            int dailyCap = priority == LlmPriority.INTERACTIVE
                    ? dailyLimit
                    : Math.max(0, dailyLimit - reservedDailyInteractive);
            if (dailyUsage >= dailyCap) {
                if (priority == LlmPriority.BACKGROUND) {
                    long count = backgroundExhaustedCount.incrementAndGet();
                    log.warn("LLM background daily budget exhausted (used={}/{}, totalDailyLimit={}, reservedDaily={}, fallbackCount={})",
                            dailyUsage, dailyCap, dailyLimit, reservedDailyInteractive, count);
                } else {
                    long count = interactiveExhaustedCount.incrementAndGet();
                    log.warn("LLM interactive daily budget exhausted (used={}/{}, fallbackCount={})",
                            dailyUsage, dailyCap, count);
                }
                return false;
            }
        }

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
        dailyUsage++;
        return true;
    }

    public synchronized int currentWindowUsage() {
        pruneExpired(clock.millis());
        return callTimestampsMs.size();
    }

    public synchronized int currentDailyUsage() {
        rolloverDayIfNeeded();
        return dailyUsage;
    }

    public long getBackgroundExhaustedCount() {
        return backgroundExhaustedCount.get();
    }

    public long getInteractiveExhaustedCount() {
        return interactiveExhaustedCount.get();
    }

    private void rolloverDayIfNeeded() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (!today.equals(currentUtcDay)) {
            currentUtcDay = today;
            dailyUsage = 0;
        }
    }

    private void pruneExpired(long nowMs) {
        long cutoff = nowMs - WINDOW_MS;
        while (!callTimestampsMs.isEmpty() && callTimestampsMs.peekFirst() <= cutoff) {
            callTimestampsMs.pollFirst();
        }
    }
}
