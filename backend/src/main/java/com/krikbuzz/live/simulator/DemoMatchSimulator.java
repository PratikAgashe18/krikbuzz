package com.krikbuzz.live.simulator;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single-leader live simulator for the "demo" match. Uses a Redis lock with atomic Lua
 * renewal and release so only one instance ticks; if the leader dies, another takes over
 * automatically and resumes from stored balls.
 */
@Component
public class DemoMatchSimulator {

    public static final String DEMO_MATCH_ID = "demo";
    public static final String LOCK_KEY = "krikbuzz:lock:simulator:" + DEMO_MATCH_ID;

    private static final Logger log = LoggerFactory.getLogger(DemoMatchSimulator.class);

    private final SimulatorProperties properties;
    private final RedisLeaderLock leaderLock;
    private final MatchBallService matchBallService;
    private final String ownerToken;
    private final AtomicBoolean leader = new AtomicBoolean(false);

    public DemoMatchSimulator(
            SimulatorProperties properties,
            RedisLeaderLock leaderLock,
            MatchBallService matchBallService,
            @Value("${krikbuzz.instance-id:app-local}") String instanceId
    ) {
        this.properties = properties;
        this.leaderLock = leaderLock;
        this.matchBallService = matchBallService;
        this.ownerToken = instanceId + ":" + UUID.randomUUID();
    }

    @Scheduled(fixedDelayString = "${krikbuzz.simulator.interval-ms:2500}", initialDelay = 1500)
    public void tick() {
        if (!properties.enabled()) {
            return;
        }
        try {
            if (!ensureLeadership()) {
                return;
            }
            matchBallService.advanceOneBall(DEMO_MATCH_ID);
        } catch (Exception ex) {
            log.warn("Demo simulator tick failed (instance token={}): {}", ownerToken, ex.getMessage());
        }
    }

    private boolean ensureLeadership() {
        long ttlMs = properties.lockTtlMs();
        if (leader.get()) {
            boolean renewed = leaderLock.renew(LOCK_KEY, ownerToken, ttlMs);
            if (!renewed) {
                leader.set(false);
                log.warn("Lost demo simulator leader lock (token={})", ownerToken);
                return false;
            }
            return true;
        }
        boolean acquired = leaderLock.tryAcquire(LOCK_KEY, ownerToken, ttlMs);
        if (acquired) {
            leader.set(true);
            log.info("Acquired demo simulator leader lock (token={}, ttlMs={})", ownerToken, ttlMs);
        }
        return acquired;
    }

    public boolean isLeader() {
        return leader.get();
    }

    public String getOwnerToken() {
        return ownerToken;
    }

    @PreDestroy
    public void shutdown() {
        if (leader.compareAndSet(true, false)) {
            try {
                leaderLock.release(LOCK_KEY, ownerToken);
                log.info("Released demo simulator leader lock (token={})", ownerToken);
            } catch (Exception ex) {
                log.warn("Failed to release demo simulator lock cleanly: {}", ex.getMessage());
            }
        }
    }
}
