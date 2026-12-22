package com.krikbuzz.live.integration;

import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.match.MatchDtos.BallDto;
import com.krikbuzz.live.match.MatchRepository;
import com.krikbuzz.live.realtime.MatchEventPublisher;
import com.krikbuzz.live.realtime.MatchEventSubscriber;
import com.krikbuzz.live.realtime.RealtimeHub;
import com.krikbuzz.live.realtime.RealtimeProperties;
import com.krikbuzz.live.simulator.MatchBallService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "krikbuzz.jwt.secret=integration-test-jwt-secret-key-at-least-32-bytes!",
                "krikbuzz.allowed-origins=http://localhost:3000,http://localhost:8080",
                "krikbuzz.simulator.enabled=false",
                "krikbuzz.realtime.redis-listener-enabled=true",
                "krikbuzz.realtime.reconcile-interval-ms=60000",
                "krikbuzz.ai.async-enabled=false"
        }
)
@Testcontainers(disabledWithoutDocker = true)
class RealtimeIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @LocalServerPort
    private int port;

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private MatchBallService matchBallService;
    @Autowired private MatchRepository matchRepository;
    @Autowired private BallRepository ballRepository;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private StringRedisTemplate redisTemplate;
    @Autowired private RedisConnectionFactory redisConnectionFactory;
    @Autowired private RealtimeHub realtimeHub;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeEach
    void resetDemo() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 3000;
        while (realtimeHub.connectedClientCount("demo") > 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(15);
        }
        jdbcTemplate.update("DELETE FROM balls");
        jdbcTemplate.update("""
                INSERT INTO match_runs (run_id, match_id, run_number, is_current, started_at, ended_at)
                VALUES ('00000000-0000-0000-0000-000000000001', 'demo', 1, TRUE, NOW(), NULL)
                ON CONFLICT (run_id) DO UPDATE SET is_current = TRUE, ended_at = NULL, run_number = 1
                """);
        jdbcTemplate.update("DELETE FROM match_runs WHERE match_id = 'demo' AND run_id <> '00000000-0000-0000-0000-000000000001'");
        jdbcTemplate.update("""
                UPDATE matches
                SET overs_limit = 20,
                    current_run_id = '00000000-0000-0000-0000-000000000001',
                    run_number = 1, last_seq = 0, innings = 1, current_over = 0, ball_in_over = 0,
                    target_runs = NULL, innings1_runs = 0, innings1_wickets = 0, innings1_balls = 0,
                    innings2_runs = 0, innings2_wickets = 0, innings2_balls = 0
                WHERE id = 'demo'
                """);
    }

    @Test
    void wsBallFieldsMatchRestAndInvalidParamsCloseCleanly() throws Exception {
        // Unknown match -> close 4004
        CompletableFuture<Integer> unknownClose = new CompletableFuture<>();
        httpClient.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=nope"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
                        unknownClose.complete(statusCode);
                        return null;
                    }
                }).get(5, TimeUnit.SECONDS);
        assertThat(unknownClose.get(5, TimeUnit.SECONDS)).isEqualTo(4004);

        // Bad since -> close 4003
        CompletableFuture<Integer> badSinceClose = new CompletableFuture<>();
        httpClient.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=abc"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
                        badSinceClose.complete(statusCode);
                        return null;
                    }
                }).get(5, TimeUnit.SECONDS);
        assertThat(badSinceClose.get(5, TimeUnit.SECONDS)).isEqualTo(4003);

        // Connect live & receive 1 ball, verify JSON fields match REST exactly
        WsCollector client = connect("/ws?matchId=demo");
        awaitConnected(1);
        matchBallService.advanceOneBall("demo", new Random(1L));
        assertThat(client.awaitCount(1, 5)).isTrue();

        // Read-only: sending client text must not break stream or echo back
        client.ws.sendText("hello from client", true).get(2, TimeUnit.SECONDS);

        JsonNode wsBall = objectMapper.readTree(client.messages.get(0));
        HttpResponse<String> restRes = httpClient.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/matches/demo/balls?since=0")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        JsonNode restBall = objectMapper.readTree(restRes.body()).get("balls").get(0);

        List<String> wsKeys = new ArrayList<>();
        wsBall.propertyNames().forEach(wsKeys::add);
        List<String> restKeys = new ArrayList<>();
        restBall.propertyNames().forEach(restKeys::add);
        Collections.sort(wsKeys);
        Collections.sort(restKeys);
        assertThat(wsKeys).isEqualTo(restKeys);
        assertThat(wsBall.get("type").asString()).isEqualTo("ball");
        assertThat(wsBall.get("seq").asLong()).isEqualTo(restBall.get("seq").asLong());
        assertThat(wsBall.get("isLegal").isBoolean()).isTrue();
        client.close();
    }

    @Test
    void reconnectWithSinceHasNoGapAndNoDuplicateWhileLiveBallsFlow() throws Exception {
        for (int i = 0; i < 6; i++) {
            matchBallService.advanceOneBall("demo", new Random(10 + i));
        }

        // Connect with since=2 while live balls 7..14 are being generated concurrently
        WsCollector client = connect("/ws?matchId=demo&since=2");
        for (int i = 0; i < 8; i++) {
            matchBallService.advanceOneBall("demo", new Random(20 + i));
        }

        assertThat(client.awaitCount(12, 8)).isTrue();
        List<Long> seqs = client.ballSeqs(objectMapper);
        assertThat(seqs).containsExactly(3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L);
        client.close();
    }

    @Test
    void outOfOrderLostAndPrunedBallsAreHandledCleanly() throws Exception {
        WsCollector client = connect("/ws?matchId=demo");
        awaitConnected(1);

        // Ball 1 normal
        BallDto b1 = matchBallService.advanceOneBall("demo", new Random(1));
        assertThat(client.awaitCount(1, 5)).isTrue();

        // Simulate ball 2 lost in Redis (written straight to DB without Redis publish)
        BallDto b2 = createBallWithoutRedisPublish();
        // Now publish ball 3 to Redis -> hub detects gap (1 -> 3), backfills 2 from DB, sends 2 then 3!
        BallDto b3 = createBallWithoutRedisPublish();
        redisTemplate.convertAndSend(MatchEventPublisher.channelFor("demo"), objectMapper.writeValueAsString(b3));
        assertThat(client.awaitCount(3, 5)).isTrue();

        // Publish stale/out-of-order ball 2 -> must NOT duplicate!
        redisTemplate.convertAndSend(MatchEventPublisher.channelFor("demo"), objectMapper.writeValueAsString(b2));
        Thread.sleep(200);
        assertThat(client.ballSeqs(objectMapper)).containsExactly(1L, 2L, 3L);

        // Lost ball 4 with NO newer ball arriving -> periodic DB reconciliation recovers it!
        createBallWithoutRedisPublish();
        realtimeHub.reconcileActiveRooms();
        assertThat(client.awaitCount(4, 5)).isTrue();
        assertThat(client.ballSeqs(objectMapper)).containsExactly(1L, 2L, 3L, 4L);

        // Permanently missing/pruned seq=5: jump straight to seq=6 -> never blocks or retries forever
        jdbcTemplate.update("UPDATE matches SET last_seq = 5 WHERE id = 'demo'");
        BallDto b6 = matchBallService.advanceOneBall("demo", new Random(6));
        assertThat(b6.seq()).isEqualTo(6L);
        assertThat(client.awaitCount(5, 5)).isTrue();
        assertThat(client.ballSeqs(objectMapper)).containsExactly(1L, 2L, 3L, 4L, 6L);
        assertThat(b1.seq()).isEqualTo(1L);
        client.close();
    }

    @Test
    void twoIndependentHubInstancesDeliverSameBallsInSameOrder() throws Exception {
        // Second independent RealtimeHub + Redis listener sharing the same Postgres & Redis
        RealtimeHub hub2 = new RealtimeHub(
                new RealtimeProperties(true, 2000, 131_072, 200, 60_000),
                matchRepository, ballRepository, objectMapper
        );
        RedisMessageListenerContainer container2 = new RedisMessageListenerContainer();
        container2.setConnectionFactory(redisConnectionFactory);
        container2.addMessageListener(new MatchEventSubscriber(hub2), new PatternTopic(MatchEventPublisher.CHANNEL_PATTERN));
        container2.afterPropertiesSet();
        container2.start();
        Thread.sleep(300);

        List<Long> hub2Seqs = new CopyOnWriteArrayList<>();
        CountDownLatch hub2Latch = new CountDownLatch(5);
        org.springframework.web.socket.WebSocketSession mockSession =
                new RecordingWebSocketSession("hub2-client", msg -> {
                    try {
                        long seq = objectMapper.readTree(msg).get("seq").asLong();
                        hub2Seqs.add(seq);
                        hub2Latch.countDown();
                    } catch (Exception ignored) {
                    }
                });
        hub2.register("demo", mockSession, null);

        WsCollector hub1Client = connect("/ws?matchId=demo");
        awaitConnected(1);
        for (int i = 0; i < 5; i++) {
            matchBallService.advanceOneBall("demo", new Random(50 + i));
        }

        assertThat(hub1Client.awaitCount(5, 5)).isTrue();
        assertThat(hub2Latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(hub1Client.ballSeqs(objectMapper)).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(hub2Seqs).containsExactly(1L, 2L, 3L, 4L, 5L);

        hub1Client.close();
        container2.stop();
        hub2.shutdown();
    }

    @Test
    void fiftyClientsReceiveEveryBallWithinOneSecond() throws Exception {
        int clientCount = 50;
        int ballsToSend = 5;
        List<WsCollector> clients = new ArrayList<>();
        for (int i = 0; i < clientCount; i++) {
            clients.add(connect("/ws?matchId=demo"));
        }
        awaitConnected(clientCount);

        AtomicLong worstDelayMs = new AtomicLong(0);
        for (int b = 0; b < ballsToSend; b++) {
            matchBallService.advanceOneBall("demo", new Random(200 + b));
        }

        int missed = 0;
        for (WsCollector c : clients) {
            if (!c.awaitCount(ballsToSend, 5)) {
                missed += (ballsToSend - c.messages.size());
            }
            for (int idx = 0; idx < c.messages.size(); idx++) {
                JsonNode node = objectMapper.readTree(c.messages.get(idx));
                Instant serverTs = Instant.parse(node.get("timestamp").asString());
                long delayMs = Duration.between(serverTs, c.receivedAt.get(idx)).toMillis();
                worstDelayMs.accumulateAndGet(Math.max(0, delayMs), Math::max);
            }
            assertThat(c.ballSeqs(objectMapper)).containsExactly(1L, 2L, 3L, 4L, 5L);
            c.close();
        }

        System.out.printf("50-client WS load check: missed=%d, worstDelayMs=%d%n", missed, worstDelayMs.get());
        assertThat(missed).isZero();
        assertThat(worstDelayMs.get()).isLessThan(1000L);
    }

    private BallDto createBallWithoutRedisPublish() {
        // Insert ball straight into DB via JDBC to simulate a dropped Redis pub/sub event
        long nextSeq = jdbcTemplate.queryForObject("SELECT last_seq + 1 FROM matches WHERE id = 'demo'", Long.class);
        java.util.UUID id = java.util.UUID.randomUUID();
        Instant now = Instant.now();
        jdbcTemplate.update("""
                INSERT INTO balls (id, match_id, run_id, seq, innings, over_num, ball_in_over,
                    batter, bowler, non_striker, runs_bat, extras, extra_type, wicket, is_legal, ball_timestamp)
                VALUES (?, 'demo', '00000000-0000-0000-0000-000000000001', ?, 1, 1, ?,
                    'Aarav Sharma', 'Omkar Pawar', 'Rohan Deshmukh', 1, 0, 'NONE', FALSE, TRUE, ?)
                """, id, nextSeq, nextSeq, java.sql.Timestamp.from(now));
        jdbcTemplate.update("UPDATE matches SET last_seq = ? WHERE id = 'demo'", nextSeq);
        return new BallDto("ball", "demo", java.util.UUID.fromString("00000000-0000-0000-0000-000000000001"),
                nextSeq, 1, 1, (int) nextSeq, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh",
                1, 0, "NONE", false, true, now);
    }

    private void awaitConnected(int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (realtimeHub.connectedClientCount("demo") < expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(15);
        }
        assertThat(realtimeHub.connectedClientCount("demo")).isGreaterThanOrEqualTo(expected);
    }

    private WsCollector connect(String pathAndQuery) throws Exception {
        WsCollector collector = new WsCollector();
        WebSocket ws = httpClient.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + pathAndQuery), collector)
                .get(5, TimeUnit.SECONDS);
        collector.ws = ws;
        return collector;
    }

    private static final class WsCollector implements WebSocket.Listener {
        WebSocket ws;
        final List<String> messages = new CopyOnWriteArrayList<>();
        final List<Instant> receivedAt = new CopyOnWriteArrayList<>();
        private final StringBuilder buf = new StringBuilder();

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buf.append(data);
            if (last) {
                receivedAt.add(Instant.now());
                messages.add(buf.toString());
                buf.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        boolean awaitCount(int expected, int timeoutSeconds) throws InterruptedException {
            long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
            while (messages.size() < expected && System.currentTimeMillis() < deadline) {
                Thread.sleep(15);
            }
            return messages.size() >= expected;
        }

        List<Long> ballSeqs(ObjectMapper mapper) throws Exception {
            List<Long> out = new ArrayList<>();
            for (String m : messages) {
                out.add(mapper.readTree(m).get("seq").asLong());
            }
            return out;
        }

        void close() {
            if (ws != null) {
                try {
                    ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(2, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static final class RecordingWebSocketSession implements org.springframework.web.socket.WebSocketSession {
        private final String id;
        private final java.util.function.Consumer<String> onText;
        private final java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean(true);
        private final AtomicInteger count = new AtomicInteger();

        RecordingWebSocketSession(String id, java.util.function.Consumer<String> onText) {
            this.id = id;
            this.onText = onText;
        }

        @Override public String getId() { return id; }
        @Override public URI getUri() { return URI.create("ws://localhost/ws?matchId=demo"); }
        @Override public org.springframework.http.HttpHeaders getHandshakeHeaders() { return new org.springframework.http.HttpHeaders(); }
        @Override public java.util.Map<String, Object> getAttributes() { return new java.util.HashMap<>(); }
        @Override public java.security.Principal getPrincipal() { return null; }
        @Override public java.net.InetSocketAddress getLocalAddress() { return null; }
        @Override public java.net.InetSocketAddress getRemoteAddress() { return null; }
        @Override public String getAcceptedProtocol() { return null; }
        @Override public void setTextMessageSizeLimit(int messageSizeLimit) {}
        @Override public int getTextMessageSizeLimit() { return 65536; }
        @Override public void setBinaryMessageSizeLimit(int messageSizeLimit) {}
        @Override public int getBinaryMessageSizeLimit() { return 65536; }
        @Override public List<org.springframework.web.socket.WebSocketExtension> getExtensions() { return List.of(); }
        @Override public boolean isOpen() { return open.get(); }
        @Override public void close() { open.set(false); }
        @Override public void close(org.springframework.web.socket.CloseStatus status) { open.set(false); }
        @Override
        public void sendMessage(org.springframework.web.socket.WebSocketMessage<?> message) {
            if (message instanceof org.springframework.web.socket.TextMessage t) {
                count.incrementAndGet();
                onText.accept(t.getPayload());
            }
        }
    }
}
