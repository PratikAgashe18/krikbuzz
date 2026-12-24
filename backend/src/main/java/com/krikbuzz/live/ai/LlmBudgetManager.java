package com.krikbuzz.live.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sliding 60-second RPM budget AND daily call cap (resetting at midnight America/Los_Angeles,
 * matching Google's Gemini quota day) that both reserve capacity for interactive requests
 * (chat moderation and Ask the Match) so background commentary/summaries cannot starve them.
 *
 * When a {@link StringRedisTemplate} is supplied, daily usage and shared HTTP 429 cooldowns
 * persist across restarts and instances. If Redis is unavailable, operations fail open to
 * local in-memory state so the live feed never stops.
 */
public class LlmBudgetManager {

    public static final ZoneId QUOTA_ZONE = ZoneId.of("America/Los_Angeles");
    private static final long WINDOW_MS = 60_000L;
    private static final long DAILY_KEY_TTL_SECONDS = 48L * 3600L;
    private static final String DAILY_KEY_PREFIX = "krikbuzz:llm:daily:";
    private static final String COOLDOWN_KEY = "krikbuzz:llm:cooldown-until-ms";
    private static final Logger log = LoggerFactory.getLogger(LlmBudgetManager.class);

    /**
     * Atomically checks current daily count against cap and increments only if allowed.
     * Returns 1 if acquired, 0 if cap reached.
     */
    private static final DefaultRedisScript<Long> TRY_ACQUIRE_DAILY_SCRIPT = new DefaultRedisScript<>(
            """
            local current = tonumber(redis.call('GET', KEYS[1]) or '0')
            local cap = tonumber(ARGV[1])
            if current >= cap then
                return 0
            end
            local nextVal = redis.call('INCR', KEYS[1])
            if nextVal == 1 then
                redis.call('EXPIRE', KEYS[1], tonumber(ARGV[2]))
            end
            return 1
            """,
            Long.class
    );

    private final int rpmLimit;
    private final int reservedInteractive;
    private final int dailyLimit;
    private final int reservedDailyInteractive;
    private final Clock clock;
    private final StringRedisTemplate redisTemplate;

    private final Deque<Long> callTimestampsMs = new ArrayDeque<>();
    private LocalDate currentQuotaDay;
    private int dailyUsage = 0;
    private volatile long localCooldownUntilMs = 0L;
    private final AtomicLong backgroundExhaustedCount = new AtomicLong(0);
    private final AtomicLong interactiveExhaustedCount = new AtomicLong(0);

    public LlmBudgetManager(int rpmLimit, int reservedInteractive) {
        this(rpmLimit, reservedInteractive, 0, 0, Clock.systemUTC(), null);
    }

    public LlmBudgetManager(int rpmLimit, int reservedInteractive, Clock clock) {
        this(rpmLimit, reservedInteractive, 0, 0, clock, null);
    }

    public LlmBudgetManager(int rpmLimit, int reservedInteractive, int dailyLimit, int reservedDailyInteractive) {
        this(rpmLimit, reservedInteractive, dailyLimit, reservedDailyInteractive, Clock.systemUTC(), null);
    }

    public LlmBudgetManager(
            int rpmLimit,
            int reservedInteractive,
            int dailyLimit,
            int reservedDailyInteractive,
            Clock clock
    ) {
        this(rpmLimit, reservedInteractive, dailyLimit, reservedDailyInteractive, clock, null);
    }

    public LlmBudgetManager(
            int rpmLimit,
            int reservedInteractive,
            int dailyLimit,
            int reservedDailyInteractive,
            Clock clock,
            StringRedisTemplate redisTemplate
    ) {
        this.rpmLimit = Math.max(0, rpmLimit);
        this.reservedInteractive = Math.max(0, Math.min(reservedInteractive, this.rpmLimit));
        this.dailyLimit = Math.max(0, dailyLimit);
        this.reservedDailyInteractive = Math.max(0, Math.min(reservedDailyInteractive, this.dailyLimit));
        this.clock = clock;
        this.redisTemplate = redisTemplate;
        this.currentQuotaDay = LocalDate.ofInstant(clock.instant(), QUOTA_ZONE);
    }

    public synchronized boolean tryAcquire(LlmPriority priority) {
        long now = clock.millis();
        pruneExpired(now);
        rolloverDayIfNeeded();

        // 1. Check RPM window first so we never burn a daily slot if RPM rejects the request.
        int cap = priority == LlmPriority.INTERACTIVE
                ? rpmLimit
                : Math.max(0, rpmLimit - reservedInteractive);

        if (callTimestampsMs.size() >= cap) {
            recordExhaustion(priority, "RPM", callTimestampsMs.size(), cap);
            return false;
        }

        // 2. Check and increment daily quota (Redis-backed when available, falling back to local memory).
        if (dailyLimit > 0) {
            int dailyCap = priority == LlmPriority.INTERACTIVE
                    ? dailyLimit
                    : Math.max(0, dailyLimit - reservedDailyInteractive);

            boolean acquiredDaily;
            if (redisTemplate != null) {
                try {
                    String key = DAILY_KEY_PREFIX + currentQuotaDay;
                    Long res = redisTemplate.execute(
                            TRY_ACQUIRE_DAILY_SCRIPT,
                            List.of(key),
                            String.valueOf(dailyCap),
                            String.valueOf(DAILY_KEY_TTL_SECONDS)
                    );
                    acquiredDaily = Long.valueOf(1L).equals(res);
                    if (acquiredDaily) {
                        dailyUsage++;
                    }
                } catch (Exception ex) {
                    log.warn("Redis daily LLM budget unavailable; falling back to local counter: {}", ex.getMessage());
                    acquiredDaily = tryAcquireDailyLocal(dailyCap);
                }
            } else {
                acquiredDaily = tryAcquireDailyLocal(dailyCap);
            }

            if (!acquiredDaily) {
                recordExhaustion(priority, "daily", currentDailyUsage(), dailyCap);
                return false;
            }
        }

        callTimestampsMs.addLast(now);
        return true;
    }

    private boolean tryAcquireDailyLocal(int dailyCap) {
        if (dailyUsage >= dailyCap) {
            return false;
        }
        dailyUsage++;
        return true;
    }

    private void recordExhaustion(LlmPriority priority, String kind, int used, int cap) {
        if (priority == LlmPriority.BACKGROUND) {
            long count = backgroundExhaustedCount.incrementAndGet();
            log.warn("LLM background {} budget exhausted (used={}/{}, totalDailyLimit={}, reservedDaily={}, totalRpmLimit={}, reservedRpm={}, fallbackCount={})",
                    kind, used, cap, dailyLimit, reservedDailyInteractive, rpmLimit, reservedInteractive, count);
        } else {
            long count = interactiveExhaustedCount.incrementAndGet();
            log.warn("LLM interactive {} budget exhausted (used={}/{}, fallbackCount={})",
                    kind, used, cap, count);
        }
    }

    /**
     * Records a shared provider HTTP 429 cooldown across background AI services
     * (commentary and innings summaries), synced via Redis when available.
     */
    public void recordRateLimitCooldown(boolean dailyQuota) {
        long durationMs = dailyQuota ? 300_000L : 60_000L;
        long until = clock.millis() + durationMs;
        if (until > localCooldownUntilMs) {
            localCooldownUntilMs = until;
        }
        if (redisTemplate != null) {
            try {
                redisTemplate.opsForValue().set(
                        COOLDOWN_KEY,
                        String.valueOf(until),
                        Duration.ofMillis(durationMs + 5_000L)
                );
            } catch (Exception ex) {
                log.warn("Failed to persist LLM cooldown in Redis (using local cooldown): {}", ex.getMessage());
            }
        }
    }

    /**
     * Returns true if background LLM calls are currently paused after a provider HTTP 429.
     */
    public boolean isInCooldown() {
        long now = clock.millis();
        if (now < localCooldownUntilMs) {
            return true;
        }
        if (redisTemplate != null) {
            try {
                String raw = redisTemplate.opsForValue().get(COOLDOWN_KEY);
                if (raw != null && !raw.isBlank()) {
                    long remoteUntil = Long.parseLong(raw.trim());
                    if (remoteUntil > localCooldownUntilMs) {
                        localCooldownUntilMs = remoteUntil;
                    }
                    return now < remoteUntil;
                }
            } catch (Exception ex) {
                log.warn("Failed to read LLM cooldown from Redis (using local cooldown): {}", ex.getMessage());
            }
        }
        return false;
    }

    public synchronized int currentWindowUsage() {
        pruneExpired(clock.millis());
        return callTimestampsMs.size();
    }

    public synchronized int currentDailyUsage() {
        rolloverDayIfNeeded();
        if (redisTemplate != null) {
            try {
                String raw = redisTemplate.opsForValue().get(DAILY_KEY_PREFIX + currentQuotaDay);
                if (raw != null && !raw.isBlank()) {
                    return Integer.parseInt(raw.trim());
                }
            } catch (Exception ex) {
                log.warn("Failed to read Redis daily LLM usage (using local counter): {}", ex.getMessage());
            }
        }
        return dailyUsage;
    }

    public LocalDate currentQuotaDay() {
        return LocalDate.ofInstant(clock.instant(), QUOTA_ZONE);
    }

    public long getBackgroundExhaustedCount() {
        return backgroundExhaustedCount.get();
    }

    public long getInteractiveExhaustedCount() {
        return interactiveExhaustedCount.get();
    }

    private void rolloverDayIfNeeded() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), QUOTA_ZONE);
        if (!today.equals(currentQuotaDay)) {
            currentQuotaDay = today;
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
