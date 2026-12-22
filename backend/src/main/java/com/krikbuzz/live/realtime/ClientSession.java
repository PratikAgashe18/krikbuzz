package com.krikbuzz.live.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.SessionLimitExceededException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Per-client WebSocket wrapper providing:
 * - bounded send time and buffer via {@link ConcurrentWebSocketSessionDecorator}
 * - strict FIFO per-client delivery decoupled from the Redis listener and other clients
 * - bounded replay buffer during DB catch-up so {@code since} produces no gap or duplicate
 * - per-session monotonic ball seq filter
 */
public class ClientSession {

    private static final Logger log = LoggerFactory.getLogger(ClientSession.class);
    private static final int MAX_REPLAY_BUFFER = 1000;

    private final String id;
    private final String matchId;
    private final ConcurrentWebSocketSessionDecorator decorator;
    private final int sendBufferLimitBytes;
    private final int sendTimeLimitMs;
    private final Executor sendExecutor;
    private final Runnable onClosed;

    private final Object stateLock = new Object();
    private boolean replaying;
    private boolean overflowedDuringReplay;
    private long lastSentBallSeq;
    private final Deque<BufferedEvent> replayBuffer = new ArrayDeque<>();

    private final Object queueLock = new Object();
    private final Deque<String> outbound = new ArrayDeque<>();
    private int outboundBytes = 0;
    private volatile long inFlightSinceMs = 0L;
    private final AtomicBoolean draining = new AtomicBoolean(false);

    public record BufferedEvent(String type, Long seq, String json) {
    }

    public ClientSession(
            WebSocketSession rawSession,
            String matchId,
            Long since,
            int sendTimeLimitMs,
            int sendBufferLimitBytes,
            Executor sendExecutor,
            Runnable onClosed
    ) {
        this.id = rawSession.getId();
        this.matchId = matchId;
        this.decorator = new ConcurrentWebSocketSessionDecorator(rawSession, sendTimeLimitMs, sendBufferLimitBytes);
        this.sendTimeLimitMs = sendTimeLimitMs;
        this.sendBufferLimitBytes = sendBufferLimitBytes;
        this.sendExecutor = sendExecutor;
        this.onClosed = onClosed;
        if (since != null) {
            this.replaying = true;
            this.lastSentBallSeq = since;
        } else {
            this.replaying = false;
            this.lastSentBallSeq = 0;
        }
    }

    public String id() {
        return id;
    }

    public String matchId() {
        return matchId;
    }

    public boolean isOpen() {
        return decorator.isOpen();
    }

    public long getLastSentBallSeq() {
        synchronized (stateLock) {
            return lastSentBallSeq;
        }
    }

    /**
     * Enqueues a live event (ball, leaderboard, chat, commentary, etc.) in strict order.
     * Never blocks waiting for a slow client socket.
     */
    public void deliverLive(String type, Long seq, String json) {
        if (!decorator.isOpen()) {
            return;
        }
        synchronized (stateLock) {
            if (replaying) {
                if (replayBuffer.size() >= MAX_REPLAY_BUFFER) {
                    if ("ball".equals(type)) {
                        overflowedDuringReplay = true;
                        return;
                    }
                    replayBuffer.pollFirst();
                }
                replayBuffer.addLast(new BufferedEvent(type, seq, json));
                return;
            }
            if ("ball".equals(type) && seq != null) {
                if (seq <= lastSentBallSeq) {
                    return;
                }
                lastSentBallSeq = seq;
            }
        }
        enqueueOutbound(json);
    }

    /**
     * Sends a DB-replayed ball synchronously on the replay worker with pacing so large
     * replays (thousands of balls) never overflow a healthy client's buffer or memory.
     */
    public boolean sendReplayBall(long seq, String json) {
        if (!decorator.isOpen()) {
            return false;
        }
        paceForReplay();
        if (!decorator.isOpen()) {
            return false;
        }
        synchronized (stateLock) {
            if (seq <= lastSentBallSeq) {
                return true;
            }
            lastSentBallSeq = seq;
        }
        return sendNow(json);
    }

    /**
     * Flushes buffered live events after a DB replay pass completes.
     * Returns {@code true} when replay is finished; returns {@code false} if the buffer
     * overflowed and another DB catch-up pass is needed.
     */
    public boolean finishReplayOrContinue() {
        List<String> toSend;
        synchronized (stateLock) {
            if (overflowedDuringReplay) {
                replayBuffer.clear();
                overflowedDuringReplay = false;
                return false;
            }
            toSend = new ArrayList<>(replayBuffer.size());
            while (!replayBuffer.isEmpty()) {
                BufferedEvent ev = replayBuffer.pollFirst();
                if ("ball".equals(ev.type()) && ev.seq() != null) {
                    if (ev.seq() <= lastSentBallSeq) {
                        continue;
                    }
                    lastSentBallSeq = ev.seq();
                }
                toSend.add(ev.json());
            }
            replaying = false;
        }
        for (String json : toSend) {
            enqueueOutbound(json);
        }
        return true;
    }

    private void enqueueOutbound(String json) {
        int size = json.getBytes(StandardCharsets.UTF_8).length;
        long started = inFlightSinceMs;
        if (started > 0L && (System.currentTimeMillis() - started) > sendTimeLimitMs) {
            log.info("Dropping slow WebSocket client {} on match '{}': send time exceeded {} ms",
                    id, matchId, sendTimeLimitMs);
            closeQuietly(CloseStatus.SESSION_NOT_RELIABLE);
            return;
        }
        synchronized (queueLock) {
            if (outboundBytes + size > sendBufferLimitBytes) {
                log.info("Dropping slow WebSocket client {} on match '{}': outbound buffer exceeded {} bytes",
                        id, matchId, sendBufferLimitBytes);
                closeQuietly(CloseStatus.SESSION_NOT_RELIABLE);
                return;
            }
            outbound.addLast(json);
            outboundBytes += size;
        }
        scheduleDrain();
    }

    private void scheduleDrain() {
        if (draining.compareAndSet(false, true)) {
            sendExecutor.execute(this::drainLoop);
        }
    }

    private void drainLoop() {
        try {
            while (decorator.isOpen()) {
                String next;
                synchronized (queueLock) {
                    next = outbound.pollFirst();
                    if (next == null) {
                        draining.set(false);
                        return;
                    }
                    outboundBytes = Math.max(0, outboundBytes - next.getBytes(StandardCharsets.UTF_8).length);
                }
                inFlightSinceMs = System.currentTimeMillis();
                boolean ok = sendNow(next);
                inFlightSinceMs = 0L;
                if (!ok) {
                    return;
                }
            }
        } finally {
            inFlightSinceMs = 0L;
            draining.set(false);
            synchronized (queueLock) {
                if (!outbound.isEmpty() && decorator.isOpen()) {
                    scheduleDrain();
                }
            }
        }
    }

    private void paceForReplay() {
        int threshold = Math.max(16_384, sendBufferLimitBytes / 2);
        long deadline = System.currentTimeMillis() + sendTimeLimitMs;
        while (decorator.isOpen() && decorator.getBufferSize() > threshold && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private boolean sendNow(String json) {
        long startNs = System.nanoTime();
        try {
            if (!decorator.isOpen()) {
                return false;
            }
            decorator.sendMessage(new TextMessage(json));
            long wsSendMs = (System.nanoTime() - startNs) / 1_000_000L;
            if (wsSendMs >= 150L) {
                log.warn("Slow WS client send id={} match='{}' wsSendMs={}", id, matchId, wsSendMs);
            }
            return true;
        } catch (SessionLimitExceededException ex) {
            log.info("Dropping slow WebSocket client {} on match '{}': {}", id, matchId, ex.getMessage());
            closeQuietly(CloseStatus.SESSION_NOT_RELIABLE);
            return false;
        } catch (IOException | IllegalStateException ex) {
            closeQuietly(CloseStatus.GOING_AWAY);
            return false;
        }
    }

    public void closeQuietly(CloseStatus status) {
        try {
            synchronized (queueLock) {
                outbound.clear();
                outboundBytes = 0;
            }
            if (decorator.isOpen()) {
                decorator.close(status);
            }
        } catch (Exception ignored) {
        } finally {
            onClosed.run();
        }
    }
}
