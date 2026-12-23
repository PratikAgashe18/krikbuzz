package com.krikbuzz.live.realtime;

import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.match.MatchDtos.BallDto;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.MatchRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Manages per-match WebSocket rooms, ordered ball fan-out, buffered DB replay,
 * gap recovery, periodic reconciliation for lost Redis messages, and extensibility
 * for future event types ("leaderboard", "chat", "commentary").
 */
@Component
@EnableConfigurationProperties(RealtimeProperties.class)
public class RealtimeHub {

    private static final Logger log = LoggerFactory.getLogger(RealtimeHub.class);

    private final RealtimeProperties properties;
    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final ObjectMapper objectMapper;
    private final MatchPresenceService presenceService;

    private final Map<String, MatchRoom> rooms = new ConcurrentHashMap<>();
    private final ExecutorService sendExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final ExecutorService replayExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public RealtimeHub(
            RealtimeProperties properties,
            MatchRepository matchRepository,
            BallRepository ballRepository,
            ObjectMapper objectMapper
    ) {
        this(properties, matchRepository, ballRepository, objectMapper, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public RealtimeHub(
            RealtimeProperties properties,
            MatchRepository matchRepository,
            BallRepository ballRepository,
            ObjectMapper objectMapper,
            MatchPresenceService presenceService
    ) {
        this.properties = properties;
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.objectMapper = objectMapper;
        this.presenceService = presenceService;
    }

    public ClientSession register(String matchId, WebSocketSession rawSession, Long since) {
        MatchRoom room = rooms.computeIfAbsent(matchId, MatchRoom::new);
        ClientSession client = new ClientSession(
                rawSession,
                matchId,
                since,
                properties.sendTimeLimitMs(),
                properties.sendBufferSizeBytes(),
                sendExecutor,
                () -> removeSession(matchId, rawSession.getId())
        );

        int localCount;
        synchronized (room.roomLock) {
            if (!room.hasBaseline) {
                long baseline = matchRepository.findById(matchId)
                        .map(MatchEntity::getLastSeq)
                        .orElse(0L);
                room.lastSeenBallSeq = baseline;
                room.hasBaseline = true;
            }
            room.sessions.put(client.id(), client);
            localCount = room.sessions.size();
        }
        if (presenceService != null) {
            presenceService.updateLocalCount(matchId, localCount);
        }

        if (since != null) {
            replayExecutor.submit(() -> runReplay(client, since));
        }
        return client;
    }

    public void unregister(String matchId, String sessionId) {
        removeSession(matchId, sessionId);
    }

    public int connectedClientCount(String matchId) {
        MatchRoom room = rooms.get(matchId);
        return room == null ? 0 : room.sessions.size();
    }

    /**
     * Processes an incoming event from Redis synchronously into each client's non-blocking
     * FIFO outbound queue (actual socket writes run on virtual threads in ClientSession).
     */
    public void onIncomingEvent(String matchId, String json) {
        processEvent(matchId, json);
    }

    /**
     * Extensible entry point for non-ball realtime events (e.g. "leaderboard", "chat", "commentary").
     */
    public void broadcastEvent(String matchId, String type, Long seq, String json) {
        MatchRoom room = rooms.get(matchId);
        if (room == null || room.sessions.isEmpty()) {
            return;
        }
        fanOut(room, type, seq, json);
    }

    void processEvent(String matchId, String json) {
        MatchRoom room = rooms.get(matchId);
        if (room == null || room.sessions.isEmpty()) {
            return;
        }

        String type;
        Long seq = null;
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode typeNode = root.get("type");
            if (typeNode == null || typeNode.isNull()) {
                return;
            }
            type = typeNode.asString();
            JsonNode seqNode = root.get("seq");
            if (seqNode != null && seqNode.canConvertToLong()) {
                seq = seqNode.asLong();
            }
        } catch (Exception ex) {
            log.warn("Ignoring malformed realtime event for match '{}': {}", matchId, ex.getMessage());
            return;
        }

        if (!"ball".equals(type) || seq == null) {
            fanOut(room, type, seq, json);
            return;
        }

        final long incomingSeq = seq;
        synchronized (room.roomLock) {
            if (room.hasBaseline && incomingSeq <= room.lastSeenBallSeq) {
                return;
            }
            if (room.hasBaseline && incomingSeq > room.lastSeenBallSeq + 1) {
                // Gap detected: read missing balls from DB (pruned balls simply won't be present).
                long fromSeq = room.lastSeenBallSeq;
                List<BallEntity> missing = ballRepository
                        .findByMatchIdAndSeqGreaterThanAndSeqLessThanOrderBySeqAsc(matchId, fromSeq, incomingSeq);
                for (BallEntity b : missing) {
                    fanOut(room, "ball", b.getSeq(), serializeBall(b));
                }
            }
            room.lastSeenBallSeq = incomingSeq;
            room.hasBaseline = true;
            fanOut(room, "ball", incomingSeq, json);
        }
    }

    /**
     * Periodically reconciles active rooms against PostgreSQL so any lost Redis message
     * is recovered even if no newer ball ever arrives. Pruned balls are skipped automatically.
     */
    @Scheduled(fixedDelayString = "${krikbuzz.realtime.reconcile-interval-ms:3000}", initialDelay = 3000)
    public void reconcileActiveRooms() {
        for (MatchRoom room : rooms.values()) {
            if (room.sessions.isEmpty()) {
                continue;
            }
            try {
                reconcileRoom(room);
            } catch (Exception ex) {
                log.warn("Realtime DB reconciliation failed for match '{}': {}", room.matchId, ex.getMessage());
            }
        }
    }

    private void reconcileRoom(MatchRoom room) {
        MatchEntity match = matchRepository.findById(room.matchId).orElse(null);
        if (match == null) {
            return;
        }
        long dbLastSeq = match.getLastSeq();
        synchronized (room.roomLock) {
            if (!room.hasBaseline) {
                room.lastSeenBallSeq = dbLastSeq;
                room.hasBaseline = true;
                return;
            }
            if (dbLastSeq <= room.lastSeenBallSeq) {
                return;
            }
            long fromSeq = room.lastSeenBallSeq;
            List<BallEntity> missing = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(
                    room.matchId, fromSeq, PageRequest.of(0, properties.replayBatchSize()));
            for (BallEntity b : missing) {
                if (b.getSeq() > room.lastSeenBallSeq) {
                    room.lastSeenBallSeq = b.getSeq();
                    fanOut(room, "ball", b.getSeq(), serializeBall(b));
                }
            }
            // Advance past permanently missing/pruned seqs once a batch finishes.
            if (missing.size() < properties.replayBatchSize() && dbLastSeq > room.lastSeenBallSeq) {
                room.lastSeenBallSeq = dbLastSeq;
            }
        }
    }

    private void runReplay(ClientSession client, long initialSince) {
        long cursor = initialSince;
        int batchSize = properties.replayBatchSize();
        try {
            while (client.isOpen()) {
                List<BallEntity> page = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(
                        client.matchId(), cursor, PageRequest.of(0, batchSize));
                for (BallEntity ball : page) {
                    if (!client.isOpen()) {
                        return;
                    }
                    String json = serializeBall(ball);
                    if (!client.sendReplayBall(ball.getSeq(), json)) {
                        return;
                    }
                    cursor = ball.getSeq();
                }
                if (page.size() < batchSize) {
                    if (client.finishReplayOrContinue()) {
                        return;
                    }
                    cursor = client.getLastSentBallSeq();
                }
            }
        } catch (Exception ex) {
            log.warn("Replay failed for client {} on match '{}': {}", client.id(), client.matchId(), ex.getMessage());
            removeSession(client.matchId(), client.id());
        }
    }

    private void fanOut(MatchRoom room, String type, Long seq, String json) {
        long startNs = System.nanoTime();
        Set<String> ids = Set.copyOf(room.sessions.keySet());
        for (String id : ids) {
            ClientSession session = room.sessions.get(id);
            if (session == null || !session.isOpen()) {
                room.sessions.remove(id);
                continue;
            }
            session.deliverLive(type, seq, json);
        }
        if ("ball".equals(type) && seq != null && !ids.isEmpty()) {
            long wsFanoutMs = (System.nanoTime() - startNs) / 1_000_000L;
            if (wsFanoutMs >= 50L) {
                log.warn("Slow WS fanout match={} seq={} clients={} wsFanoutMs={}",
                        room.matchId, seq, ids.size(), wsFanoutMs);
            } else {
                log.info("WS fanout match={} seq={} clients={} wsFanoutMs={}",
                        room.matchId, seq, ids.size(), wsFanoutMs);
            }
        }
    }

    private String serializeBall(BallEntity ball) {
        return objectMapper.writeValueAsString(BallDto.from(ball));
    }

    private void removeSession(String matchId, String sessionId) {
        final int[] remaining = {0};
        rooms.computeIfPresent(matchId, (id, room) -> {
            synchronized (room.roomLock) {
                room.sessions.remove(sessionId);
                remaining[0] = room.sessions.size();
                return room.sessions.isEmpty() ? null : room;
            }
        });
        if (presenceService != null) {
            presenceService.updateLocalCount(matchId, remaining[0]);
        }
    }

    @PreDestroy
    public void shutdown() {
        sendExecutor.shutdownNow();
        replayExecutor.shutdownNow();
    }

    private static final class MatchRoom {
        final String matchId;
        final Object roomLock = new Object();
        final Map<String, ClientSession> sessions = new ConcurrentHashMap<>();
        boolean hasBaseline = false;
        long lastSeenBallSeq = 0;

        MatchRoom(String matchId) {
            this.matchId = matchId;
        }
    }
}
