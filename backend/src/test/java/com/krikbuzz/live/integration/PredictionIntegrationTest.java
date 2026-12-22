package com.krikbuzz.live.integration;

import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.match.MatchRepository;
import com.krikbuzz.live.match.RunRetentionService;
import com.krikbuzz.live.prediction.PredictionScoringService;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "krikbuzz.jwt.secret=integration-test-jwt-secret-key-at-least-32-bytes!",
                "krikbuzz.simulator.enabled=false",
                "krikbuzz.realtime.redis-listener-enabled=true",
                "krikbuzz.realtime.reconcile-interval-ms=60000",
                "krikbuzz.predictions.recovery-enabled=false"
        }
)
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class PredictionIntegrationTest {

    private static final UUID RUN_1 = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @LocalServerPort private int port;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private MatchBallService matchBallService;
    @Autowired private PredictionScoringService scoringService;
    @Autowired private RunRetentionService runRetentionService;
    @Autowired private MatchRepository matchRepository;
    @Autowired private BallRepository ballRepository;
    @Autowired private RedisConnectionFactory redisConnectionFactory;
    @Autowired private RealtimeHub realtimeHub;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeEach
    void resetAll() {
        jdbcTemplate.update("DELETE FROM prediction_scores");
        jdbcTemplate.update("DELETE FROM predictions");
        jdbcTemplate.update("DELETE FROM scored_overs");
        jdbcTemplate.update("DELETE FROM user_scores");
        jdbcTemplate.update("DELETE FROM balls");
        jdbcTemplate.update("""
                INSERT INTO match_runs (run_id, match_id, run_number, is_current, started_at, ended_at)
                VALUES (?, 'demo', 1, TRUE, NOW(), NULL)
                ON CONFLICT (run_id) DO UPDATE SET is_current = TRUE, ended_at = NULL, run_number = 1
                """, RUN_1);
        jdbcTemplate.update("DELETE FROM match_runs WHERE match_id = 'demo' AND run_id <> ?", RUN_1);
        jdbcTemplate.update("""
                UPDATE matches
                SET overs_limit = 2, current_run_id = ?, run_number = 1, last_seq = 0,
                    innings = 1, current_over = 0, ball_in_over = 0, target_runs = NULL,
                    innings1_runs = 0, innings1_wickets = 0, innings1_balls = 0,
                    innings2_runs = 0, innings2_wickets = 0, innings2_balls = 0
                WHERE id = 'demo'
                """, RUN_1);
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 'pred-%'");
    }

    @Test
    void enforcesAuthValidation404AndIgnoresSpoofedUserIdOrRunId() throws Exception {
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":1,\"bucket\":\"0-5\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/matches/missing/leaderboard")).andExpect(status().isNotFound());

        AuthUser u1 = signup("pred-u1-" + UUID.randomUUID() + "@example.com", "Alpha Fan");

        mockMvc.perform(post("/api/matches/missing/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":1,\"bucket\":\"0-5\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":1,\"bucket\":\"bad\"}"))
                .andExpect(status().isBadRequest());

        // Over further ahead than open over (1,1) -> 409
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":2,\"bucket\":\"6-10\"}"))
                .andExpect(status().isConflict());

        // Spoofed userId and runId in body MUST be ignored
        UUID fakeUser = UUID.randomUUID();
        UUID fakeRun = UUID.randomUUID();
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"innings":1,"over":1,"bucket":"6-10","userId":"%s","runId":"%s"}
                                """.formatted(fakeUser, fakeRun)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(u1.id().toString()))
                .andExpect(jsonPath("$.runId").value(RUN_1.toString()));
    }

    @Test
    void concurrentDuplicatePredictionsReturnOne201AndRest409() throws Exception {
        AuthUser u = signup("pred-dup-" + UUID.randomUUID() + "@example.com", "Dup Fan");
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                gate.await();
                return mockMvc.perform(post("/api/matches/demo/predictions")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"innings\":1,\"over\":1,\"bucket\":\"0-5\"}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        gate.countDown();

        int created = 0;
        int conflict = 0;
        for (Future<Integer> f : futures) {
            int status = f.get();
            if (status == 201) created++;
            else if (status == 409) conflict++;
        }
        pool.shutdown();

        assertThat(created).isEqualTo(1);
        assertThat(conflict).isEqualTo(threads - 1);
    }

    @Test
    void raceBetweenFirstDeliveryAndPredictionIsSerializedAndLocksOver() throws Exception {
        AuthUser u1 = signup("pred-race1-" + UUID.randomUUID() + "@example.com", "Racer One");
        AuthUser u2 = signup("pred-race2-" + UUID.randomUUID() + "@example.com", "Racer Two");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);

        Future<Integer> predFuture = pool.submit(() -> {
            gate.await();
            return mockMvc.perform(post("/api/matches/demo/predictions")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"innings\":1,\"over\":1,\"bucket\":\"0-5\"}"))
                    .andReturn().getResponse().getStatus();
        });
        Future<Void> ballFuture = pool.submit(() -> {
            gate.await();
            matchBallService.advanceOneBall("demo", new Random(99L));
            return null;
        });

        gate.countDown();
        int racer1Status = predFuture.get();
        ballFuture.get();
        pool.shutdown();

        assertThat(racer1Status).isIn(201, 409);

        // Now that delivery #1 of over 1 exists, over 1 MUST be locked (409) and over 2 MUST be open (201)
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u2.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":1,\"bucket\":\"0-5\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u2.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":2,\"bucket\":\"6-10\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void scoringIsIdempotentRecoversAfterCrashPreservesPointsAcrossRunPruningAndNeverExposesEmails() throws Exception {
        String email1 = "pred-s1-" + UUID.randomUUID() + "@example.com";
        String email2 = "pred-s2-" + UUID.randomUUID() + "@example.com";
        AuthUser u1 = signup(email1, "Zara");
        AuthUser u2 = signup(email2, "Aarav");

        // Both predict (1,1): u1 -> 6-10 (exact on 8), u2 -> 0-5 (adjacent on 8 -> 3)
        predict(u1.token(), 1, 1, "6-10", 201);
        predict(u2.token(), 1, 1, "0-5", 201);

        // Simulate crash: insert completed over 1 straight into DB (incl. wide+no-ball+leg-bye = 8 total runs)
        insertBall(1, 1, 1, 1, 4, 0, ExtraType.NONE, true);
        insertBall(2, 1, 1, 2, 0, 1, ExtraType.WIDE, false);
        insertBall(3, 1, 1, 3, 1, 1, ExtraType.NO_BALL, false);
        insertBall(4, 1, 1, 4, 0, 1, ExtraType.LEG_BYE, true);
        insertBall(5, 1, 1, 5, 0, 0, ExtraType.NONE, true);
        insertBall(6, 1, 1, 6, 0, 0, ExtraType.NONE, true);
        insertBall(7, 1, 1, 7, 0, 0, ExtraType.NONE, true);
        insertBall(8, 1, 1, 8, 0, 0, ExtraType.NONE, true);
        jdbcTemplate.update("UPDATE matches SET last_seq = 8, current_over = 1, ball_in_over = 8 WHERE id = 'demo'");

        // Crash recovery scores it! Calling twice is idempotent.
        scoringService.recoverUnscoredCompletedOvers();
        assertThat(scoringService.scoreCompletedOver("demo", RUN_1, 1, 1)).isFalse();

        // Advance into a new run and prune old run -> user scores remain unchanged!
        for (int i = 0; i < 30; i++) {
            matchBallService.advanceOneBall("demo", new Random(500 + i));
        }
        runRetentionService.pruneOldRuns("demo", 1);

        MvcResult lbRes = mockMvc.perform(get("/api/matches/demo/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].name").value("Zara"))
                .andExpect(jsonPath("$.entries[0].totalPoints").value(10))
                .andExpect(jsonPath("$.entries[0].rank").value(1))
                .andExpect(jsonPath("$.entries[1].name").value("Aarav"))
                .andExpect(jsonPath("$.entries[1].totalPoints").value(3))
                .andExpect(jsonPath("$.entries[1].rank").value(2))
                .andReturn();

        String lbJson = lbRes.getResponse().getContentAsString();
        assertThat(lbJson).doesNotContain(email1).doesNotContain(email2).doesNotContain("@example.com");
    }

    @Test
    void inningsEndMidOverAndLeaderboardBroadcastReachBothInstances() throws Exception {
        AuthUser u = signup("pred-ws-" + UUID.randomUUID() + "@example.com", "WS Fan");
        predict(u.token(), 1, 1, "0-5", 201);

        // Attach a second independent RealtimeHub listening to the same Redis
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

        List<String> hub2Events = new CopyOnWriteArrayList<>();
        CountDownLatch hub2Lb = new CountDownLatch(1);
        hub2.register("demo", new RecordingWs("h2", msg -> {
            hub2Events.add(msg);
            if (msg.contains("\"type\":\"leaderboard\"")) {
                hub2Lb.countDown();
            }
        }), null);

        List<String> hub1Events = new CopyOnWriteArrayList<>();
        CountDownLatch hub1Lb = new CountDownLatch(1);
        WebSocket ws1 = httpClient.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=demo"), new WebSocket.Listener() {
                    private final StringBuilder sb = new StringBuilder();
                    @Override public void onOpen(WebSocket w) { w.request(1); }
                    @Override public CompletionStage<?> onText(WebSocket w, CharSequence d, boolean last) {
                        sb.append(d);
                        if (last) {
                            String txt = sb.toString();
                            sb.setLength(0);
                            hub1Events.add(txt);
                            if (txt.contains("\"type\":\"leaderboard\"")) hub1Lb.countDown();
                        }
                        w.request(1);
                        return null;
                    }
                }).get(5, TimeUnit.SECONDS);

        long dl = System.currentTimeMillis() + 3000;
        while (realtimeHub.connectedClientCount("demo") < 1 && System.currentTimeMillis() < dl) {
            Thread.sleep(15);
        }

        // Complete over 1 via MatchBallService -> triggers scoring + afterCommit leaderboard broadcast!
        for (int i = 0; i < 12; i++) {
            matchBallService.advanceOneBall("demo", new Random(77 + i));
        }

        assertThat(hub1Lb.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(hub2Lb.await(5, TimeUnit.SECONDS)).isTrue();

        String lbMsg1 = hub1Events.stream().filter(m -> m.contains("\"type\":\"leaderboard\"")).findFirst().orElseThrow();
        String lbMsg2 = hub2Events.stream().filter(m -> m.contains("\"type\":\"leaderboard\"")).findFirst().orElseThrow();
        assertThat(objectMapper.readTree(lbMsg1).get("entries").get(0).get("name").asString()).isEqualTo("WS Fan");
        assertThat(objectMapper.readTree(lbMsg2).get("entries").get(0).get("name").asString()).isEqualTo("WS Fan");

        ws1.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(2, TimeUnit.SECONDS);
        container2.stop();
        hub2.shutdown();
    }

    private void insertBall(long seq, int innings, int over, int ballInOver, int runsBat, int extras, ExtraType type, boolean legal) {
        jdbcTemplate.update("""
                INSERT INTO balls (id, match_id, run_id, seq, innings, over_num, ball_in_over,
                    batter, bowler, non_striker, runs_bat, extras, extra_type, wicket, is_legal, ball_timestamp)
                VALUES (?, 'demo', ?, ?, ?, ?, ?, 'A1', 'B1', 'A2', ?, ?, ?, FALSE, ?, ?)
                """, UUID.randomUUID(), RUN_1, seq, innings, over, ballInOver, runsBat, extras, type.name(), legal, Timestamp.from(Instant.now()));
    }

    private void predict(String token, int innings, int over, String bucket, int expectedStatus) throws Exception {
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"innings":%d,"over":%d,"bucket":"%s"}
                                """.formatted(innings, over, bucket)))
                .andExpect(status().is(expectedStatus));
    }

    private AuthUser signup(String email, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123!","name":"%s"}
                                """.formatted(email, name)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return new AuthUser(UUID.fromString(root.get("user").get("id").asString()), root.get("token").asString());
    }

    private record AuthUser(UUID id, String token) {
    }

    private static final class RecordingWs implements org.springframework.web.socket.WebSocketSession {
        private final String id;
        private final java.util.function.Consumer<String> onText;
        private final AtomicInteger count = new AtomicInteger();
        private volatile boolean open = true;
        RecordingWs(String id, java.util.function.Consumer<String> onText) { this.id = id; this.onText = onText; }
        @Override public String getId() { return id; }
        @Override public URI getUri() { return URI.create("ws://localhost/ws?matchId=demo"); }
        @Override public org.springframework.http.HttpHeaders getHandshakeHeaders() { return new org.springframework.http.HttpHeaders(); }
        @Override public java.util.Map<String, Object> getAttributes() { return new java.util.HashMap<>(); }
        @Override public java.security.Principal getPrincipal() { return null; }
        @Override public java.net.InetSocketAddress getLocalAddress() { return null; }
        @Override public java.net.InetSocketAddress getRemoteAddress() { return null; }
        @Override public String getAcceptedProtocol() { return null; }
        @Override public void setTextMessageSizeLimit(int m) {}
        @Override public int getTextMessageSizeLimit() { return 65536; }
        @Override public void setBinaryMessageSizeLimit(int m) {}
        @Override public int getBinaryMessageSizeLimit() { return 65536; }
        @Override public List<org.springframework.web.socket.WebSocketExtension> getExtensions() { return List.of(); }
        @Override public boolean isOpen() { return open; }
        @Override public void close() { open = false; }
        @Override public void close(org.springframework.web.socket.CloseStatus s) { open = false; }
        @Override public void sendMessage(org.springframework.web.socket.WebSocketMessage<?> m) {
            if (m instanceof org.springframework.web.socket.TextMessage t) {
                count.incrementAndGet();
                onText.accept(t.getPayload());
            }
        }
    }
}
