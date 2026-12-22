package com.krikbuzz.live.ai;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Atomic Redis sliding-window rate limiter for POST /api/matches/{id}/ask.
 * Defaults to 5 questions per 60 seconds per user.
 */
@Component
@EnableConfigurationProperties(AiProperties.class)
public class AskRateLimiter {

    private static final String KEY_PREFIX = "krikbuzz:rl:ask:";

    private static final DefaultRedisScript<Long> SLIDING_WINDOW_SCRIPT = new DefaultRedisScript<>(
            """
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local member = ARGV[4]

            redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window)
            local count = redis.call('ZCARD', key)
            if count >= limit then
                return 0
            end
            redis.call('ZADD', key, now, member)
            redis.call('PEXPIRE', key, window)
            return 1
            """,
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final AiProperties properties;

    public AskRateLimiter(StringRedisTemplate redisTemplate, AiProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public boolean allow(UUID userId) {
        return allow(userId, System.currentTimeMillis());
    }

    public boolean allow(UUID userId, long nowMs) {
        String key = KEY_PREFIX + userId;
        String member = nowMs + ":" + UUID.randomUUID();
        Long result = redisTemplate.execute(
                SLIDING_WINDOW_SCRIPT,
                List.of(key),
                String.valueOf(nowMs),
                String.valueOf(properties.askRateLimitWindowMs()),
                String.valueOf(properties.askRateLimitMax()),
                member
        );
        return Long.valueOf(1L).equals(result);
    }

    public int maxQuestions() {
        return properties.askRateLimitMax();
    }

    public long windowSeconds() {
        return Math.max(1L, properties.askRateLimitWindowMs() / 1000L);
    }
}
