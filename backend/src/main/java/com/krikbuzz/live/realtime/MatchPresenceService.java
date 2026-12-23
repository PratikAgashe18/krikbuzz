package com.krikbuzz.live.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks connected WebSocket viewer counts per match across all app instances using
 * Redis TTL keys so live AI commentary runs only while at least one viewer is watching.
 */
@Component
public class MatchPresenceService {

    static final Duration PRESENCE_TTL = Duration.ofSeconds(30);
    private static final String INSTANCES_SET_PREFIX = "krikbuzz:ws:instances:";
    private static final String COUNT_KEY_PREFIX = "krikbuzz:ws:presence:";
    private static final Logger log = LoggerFactory.getLogger(MatchPresenceService.class);

    private final StringRedisTemplate redisTemplate;
    private final String instanceId;
    private final Map<String, Integer> localCounts = new ConcurrentHashMap<>();

    public MatchPresenceService(
            StringRedisTemplate redisTemplate,
            @Value("${krikbuzz.instance-id:app-local}") String instanceId
    ) {
        this.redisTemplate = redisTemplate;
        this.instanceId = instanceId;
    }

    public static String instancesSetKey(String matchId) {
        return INSTANCES_SET_PREFIX + matchId;
    }

    public static String countKey(String matchId, String instanceId) {
        return COUNT_KEY_PREFIX + matchId + ":" + instanceId;
    }

    /**
     * Updates this instance's active viewer count for the given match and mirrors it to Redis.
     */
    public void updateLocalCount(String matchId, int count) {
        int clamped = Math.max(0, count);
        if (clamped == 0) {
            localCounts.remove(matchId);
        } else {
            localCounts.put(matchId, clamped);
        }
        publishToRedis(matchId, clamped);
    }

    /**
     * Periodically refreshes TTLs for active local rooms so Redis entries stay alive
     * while a match has viewers and expire automatically if an instance crashes.
     */
    @Scheduled(fixedDelay = 10_000L, initialDelay = 10_000L)
    public void refreshHeartbeats() {
        for (Map.Entry<String, Integer> entry : localCounts.entrySet()) {
            publishToRedis(entry.getKey(), entry.getValue());
        }
    }

    public boolean hasActiveViewers(String matchId) {
        if (localCounts.getOrDefault(matchId, 0) > 0) {
            return true;
        }
        return totalConnectedViewers(matchId) > 0;
    }

    public int totalConnectedViewers(String matchId) {
        int local = localCounts.getOrDefault(matchId, 0);
        try {
            String setKey = instancesSetKey(matchId);
            Set<String> instances = redisTemplate.opsForSet().members(setKey);
            if (instances == null || instances.isEmpty()) {
                return local;
            }
            List<String> instanceList = new ArrayList<>(instances);
            List<String> keys = instanceList.stream()
                    .map(inst -> countKey(matchId, inst))
                    .toList();
            List<String> values = redisTemplate.opsForValue().multiGet(keys);

            int total = 0;
            boolean sawSelf = false;
            for (int i = 0; i < instanceList.size(); i++) {
                String inst = instanceList.get(i);
                String raw = (values != null && i < values.size()) ? values.get(i) : null;
                if (inst.equals(instanceId)) {
                    sawSelf = true;
                    total += local;
                    continue;
                }
                if (raw == null) {
                    redisTemplate.opsForSet().remove(setKey, inst);
                    continue;
                }
                try {
                    int n = Integer.parseInt(raw);
                    if (n > 0) {
                        total += n;
                    }
                } catch (NumberFormatException ignored) {
                    redisTemplate.opsForSet().remove(setKey, inst);
                }
            }
            if (!sawSelf) {
                total += local;
            }
            return total;
        } catch (Exception ex) {
            log.debug("Redis presence read failed for match '{}' (falling back to local={}): {}",
                    matchId, local, ex.getMessage());
            return local;
        }
    }

    private void publishToRedis(String matchId, int count) {
        try {
            String setKey = instancesSetKey(matchId);
            String key = countKey(matchId, instanceId);
            if (count <= 0) {
                redisTemplate.delete(key);
                redisTemplate.opsForSet().remove(setKey, instanceId);
            } else {
                redisTemplate.opsForValue().set(key, String.valueOf(count), PRESENCE_TTL);
                redisTemplate.opsForSet().add(setKey, instanceId);
            }
        } catch (Exception ex) {
            log.debug("Redis presence update failed for match '{}': {}", matchId, ex.getMessage());
        }
    }
}
