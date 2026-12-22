package com.krikbuzz.live.simulator;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Distributed Redis lock with owner token, atomic Lua renewal, and atomic Lua release.
 */
@Component
public class RedisLeaderLock {

    private static final DefaultRedisScript<Long> RENEW_SCRIPT = new DefaultRedisScript<>(
            """
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('PEXPIRE', KEYS[1], ARGV[2])
            else
                return 0
            end
            """,
            Long.class
    );

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            """
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            else
                return 0
            end
            """,
            Long.class
    );

    private final StringRedisTemplate redisTemplate;

    public RedisLeaderLock(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public boolean tryAcquire(String lockKey, String ownerToken, long ttlMs) {
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(lockKey, ownerToken, Duration.ofMillis(ttlMs));
        return Boolean.TRUE.equals(acquired);
    }

    public boolean renew(String lockKey, String ownerToken, long ttlMs) {
        Long result = redisTemplate.execute(
                RENEW_SCRIPT,
                List.of(lockKey),
                ownerToken,
                String.valueOf(ttlMs)
        );
        return Long.valueOf(1L).equals(result);
    }

    public boolean release(String lockKey, String ownerToken) {
        Long result = redisTemplate.execute(
                RELEASE_SCRIPT,
                List.of(lockKey),
                ownerToken
        );
        return Long.valueOf(1L).equals(result);
    }
}
