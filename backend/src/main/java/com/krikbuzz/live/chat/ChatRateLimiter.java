package com.krikbuzz.live.chat;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Atomic Redis sliding-window rate limiter: 5 messages per 10 seconds per user.
 */
@Component
public class ChatRateLimiter {

    public static final int MAX_MESSAGES = 5;
    public static final long WINDOW_MS = 10_000L;
    private static final String KEY_PREFIX = "krikbuzz:rl:chat:";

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

    public ChatRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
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
                String.valueOf(WINDOW_MS),
                String.valueOf(MAX_MESSAGES),
                member
        );
        return Long.valueOf(1L).equals(result);
    }
}
