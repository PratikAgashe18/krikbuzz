package com.krikbuzz.live.realtime;

import com.krikbuzz.live.match.MatchDtos.BallDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

/**
 * Publishes realtime match events to Redis Pub/Sub strictly after DB commit.
 * A Redis publish failure is logged and swallowed so it never rolls back a commit
 * or stops the simulator.
 */
@Component
public class MatchEventPublisher {

    public static final String CHANNEL_PREFIX = "krikbuzz:match:";
    public static final String CHANNEL_PATTERN = CHANNEL_PREFIX + "*";

    private static final Logger log = LoggerFactory.getLogger(MatchEventPublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public MatchEventPublisher(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public static String channelFor(String matchId) {
        return CHANNEL_PREFIX + matchId;
    }

    public void publishBallAfterCommit(BallDto ball) {
        publishAfterCommit(ball.matchId(), ball);
    }

    public void publishAfterCommit(String matchId, Object payload) {
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            log.warn("Failed to serialize realtime event for match '{}': {}", matchId, ex.getMessage());
            return;
        }
        publishRawAfterCommit(matchId, json);
    }

    public void publishRawAfterCommit(String matchId, String rawJson) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendSafely(matchId, rawJson);
                }
            });
        } else {
            sendSafely(matchId, rawJson);
        }
    }

    private void sendSafely(String matchId, String rawJson) {
        try {
            redisTemplate.convertAndSend(channelFor(matchId), rawJson);
        } catch (Exception ex) {
            log.warn("Redis publish failed for match '{}' (simulator continues; DB reconciliation will recover): {}",
                    matchId, ex.getMessage());
        }
    }
}
