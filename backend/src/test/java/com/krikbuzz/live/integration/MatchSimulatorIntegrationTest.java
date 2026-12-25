package com.krikbuzz.live.integration;

import com.krikbuzz.live.auth.AdminSeeder;
import com.krikbuzz.live.match.MatchDtos.BallDto;
import com.krikbuzz.live.match.RunRetentionService;
import com.krikbuzz.live.simulator.MatchBallService;
import com.krikbuzz.live.simulator.RedisLeaderLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "krikbuzz.jwt.secret=integration-test-jwt-secret-key-at-least-32-bytes!",
        "krikbuzz.admin.email=admin@krikbuzz.test",
        "krikbuzz.admin.password=AdminPass123!",
        "krikbuzz.admin.name=Test Admin",
        "krikbuzz.simulator.enabled=false",
        "krikbuzz.simulator.retain-demo-runs=3"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class MatchSimulatorIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MatchBallService matchBallService;

    @Autowired
    private RunRetentionService runRetentionService;

    @Autowired
    private RedisLeaderLock redisLeaderLock;

    @Autowired
    private AdminSeeder adminSeeder;

    @BeforeEach
    void resetMatch() {
        adminSeeder.seed();
        jdbcTemplate.update("DELETE FROM balls");
        jdbcTemplate.update("DELETE FROM innings_summaries");
        jdbcTemplate.update("""
                INSERT INTO match_runs (run_id, match_id, run_number, is_current, started_at, ended_at)
                VALUES ('00000000-0000-0000-0000-000000000001', 'demo', 1, TRUE, NOW(), NULL)
                ON CONFLICT (run_id) DO UPDATE
                SET is_current = TRUE, ended_at = NULL, run_number = 1
                """);
        jdbcTemplate.update("DELETE FROM match_runs WHERE match_id = 'demo' AND run_id <> '00000000-0000-0000-0000-000000000001'");
        jdbcTemplate.update("""
                UPDATE matches
                SET overs_limit = 1,
                    current_run_id = '00000000-0000-0000-0000-000000000001',
                    run_number = 1,
                    last_seq = 0,
                    innings = 1,
                    current_over = 0,
                    ball_in_over = 0,
                    target_runs = NULL,
                    innings1_runs = 0,
                    innings1_wickets = 0,
                    innings1_balls = 0,
                    innings2_runs = 0,
                    innings2_wickets = 0,
                    innings2_balls = 0
                WHERE id = 'demo'
                """);
    }

    @Test
    void endpointsValidateErrorsAndReturnExactBallAndScorecardContract() throws Exception {
        mockMvc.perform(get("/api/matches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("demo"));

        mockMvc.perform(get("/api/matches/missing/balls")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
        mockMvc.perform(get("/api/matches/missing/scorecard")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
        mockMvc.perform(get("/api/matches/missing/full-scorecard")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
        mockMvc.perform(get("/api/matches/demo/balls?since=abc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mockMvc.perform(get("/api/matches/demo/balls?since=-1")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Simulate 4 balls -> verify exact fields, since filter, and scorecard snapshot
        for (int i = 0; i < 4; i++) {
            matchBallService.advanceOneBall("demo", new Random(100 + i));
        }

        mockMvc.perform(get("/api/matches/demo/balls?since=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls.length()").value(2))
                .andExpect(jsonPath("$.balls[0].seq").value(3))
                .andExpect(jsonPath("$.balls[0].type").value("ball"))
                .andExpect(jsonPath("$.balls[0].matchId").value("demo"))
                .andExpect(jsonPath("$.balls[0].runId").isNotEmpty())
                .andExpect(jsonPath("$.balls[0].innings").value(1))
                .andExpect(jsonPath("$.balls[0].over").value(1))
                .andExpect(jsonPath("$.balls[0].ballInOver").isNumber())
                .andExpect(jsonPath("$.balls[0].batter").isNotEmpty())
                .andExpect(jsonPath("$.balls[0].bowler").isNotEmpty())
                .andExpect(jsonPath("$.balls[0].nonStriker").isNotEmpty())
                .andExpect(jsonPath("$.balls[0].runsBat").isNumber())
                .andExpect(jsonPath("$.balls[0].extras").isNumber())
                .andExpect(jsonPath("$.balls[0].extraType").isNotEmpty())
                .andExpect(jsonPath("$.balls[0].wicket").isBoolean())
                .andExpect(jsonPath("$.balls[0].isLegal").isBoolean())
                .andExpect(jsonPath("$.balls[0].timestamp").isNotEmpty())
                .andExpect(jsonPath("$.balls[1].seq").value(4));

        MvcResult scRes = mockMvc.perform(get("/api/matches/demo/scorecard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastSeq").value(4))
                .andExpect(jsonPath("$.batters").isArray())
                .andExpect(jsonPath("$.bowlers").isArray())
                .andExpect(jsonPath("$.extras.total").isNumber())
                .andReturn();
        JsonNode sc = objectMapper.readTree(scRes.getResponse().getContentAsString());

        MvcResult ballsRes = mockMvc.perform(get("/api/matches/demo/balls?since=0"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode balls = objectMapper.readTree(ballsRes.getResponse().getContentAsString()).get("balls");
        int sumRuns = 0;
        for (JsonNode b : balls) {
            sumRuns += b.get("runsBat").asInt() + b.get("extras").asInt();
        }
        assertThat(sc.get("runs").asInt()).isEqualTo(sumRuns);

        // Full scorecard endpoint: public, innings1 matches scorecard, innings2 not started yet
        MvcResult fscRes = mockMvc.perform(get("/api/matches/demo/full-scorecard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastSeq").value(4))
                .andExpect(jsonPath("$.innings1.started").value(true))
                .andExpect(jsonPath("$.innings1.runs").value(sumRuns))
                .andExpect(jsonPath("$.innings1.batters").isArray())
                .andExpect(jsonPath("$.innings1.bowlers").isArray())
                .andExpect(jsonPath("$.innings1.fallOfWickets").isArray())
                .andExpect(jsonPath("$.innings2.started").value(false))
                .andExpect(jsonPath("$.innings2.batters.length()").value(0))
                .andReturn();
        JsonNode fsc = objectMapper.readTree(fscRes.getResponse().getContentAsString());
        JsonNode inn1 = fsc.get("innings1");
        int batterRuns = 0;
        for (JsonNode b : inn1.get("batters")) {
            batterRuns += b.get("runs").asInt();
        }
        assertThat(batterRuns + inn1.get("extras").get("total").asInt()).isEqualTo(inn1.get("runs").asInt());
    }

    @Test
    void loopingStartsNewRunIdKeepsSeqIncreasingAndPruningNeverDeletesCurrentRun() {
        Random rng = new Random(7L);
        Set<UUID> seenRunIds = new HashSet<>();
        long lastSeq = 0;

        // With overs_limit=1, advancing 45 balls completes multiple full matches (loops)
        for (int i = 0; i < 45; i++) {
            BallDto ball = matchBallService.advanceOneBall("demo", rng);
            assertThat(ball.seq()).isEqualTo(lastSeq + 1);
            lastSeq = ball.seq();
            seenRunIds.add(ball.runId());
        }

        assertThat(seenRunIds.size()).isGreaterThanOrEqualTo(3);

        // Verify current run balls are NEVER pruned even with retainCount = 1
        UUID currentRunId = jdbcTemplate.queryForObject(
                "SELECT current_run_id FROM matches WHERE id = 'demo'", UUID.class);
        Integer currentRunBallsBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM balls WHERE run_id = ?", Integer.class, currentRunId);
        runRetentionService.pruneOldRuns("demo", 1);
        Integer currentRunBallsAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM balls WHERE run_id = ?", Integer.class, currentRunId);
        assertThat(currentRunBallsAfter).isEqualTo(currentRunBallsBefore).isGreaterThan(0);

        // After pruning, next ball still continues monotonic seq!
        BallDto nextBall = matchBallService.advanceOneBall("demo", rng);
        assertThat(nextBall.seq()).isEqualTo(lastSeq + 1);
    }

    @Test
    void concurrentBallCreationProducesNoDuplicateOrSkippedSeq() throws Exception {
        int threads = 4;
        int ballsPerThread = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<List<Long>>> futures = new ArrayList<>();

        for (int t = 0; t < threads; t++) {
            final int seed = t + 1;
            futures.add(pool.submit(() -> {
                gate.await();
                List<Long> seqs = new ArrayList<>();
                Random rng = new Random(seed);
                for (int i = 0; i < ballsPerThread; i++) {
                    seqs.add(matchBallService.advanceOneBall("demo", rng).seq());
                }
                return seqs;
            }));
        }
        gate.countDown();

        List<Long> allSeqs = new ArrayList<>();
        for (Future<List<Long>> f : futures) {
            allSeqs.addAll(f.get());
        }
        pool.shutdown();

        allSeqs.sort(Long::compareTo);
        assertThat(allSeqs).hasSize(threads * ballsPerThread);
        for (int i = 0; i < allSeqs.size(); i++) {
            assertThat(allSeqs.get(i)).isEqualTo(i + 1L);
        }
    }

    @Test
    void redisLeaderLockPreventsForeignRenewOrReleaseAndAllowsTakeoverAfterExpiry() {
        String key = "krikbuzz:test:lock:" + UUID.randomUUID();
        String ownerA = "app-a:" + UUID.randomUUID();
        String ownerB = "app-b:" + UUID.randomUUID();

        assertThat(redisLeaderLock.tryAcquire(key, ownerA, 1500)).isTrue();
        assertThat(redisLeaderLock.tryAcquire(key, ownerB, 1500)).isFalse();
        assertThat(redisLeaderLock.renew(key, ownerB, 1500)).isFalse();
        assertThat(redisLeaderLock.release(key, ownerB)).isFalse();
        assertThat(redisLeaderLock.renew(key, ownerA, 1000)).isTrue();

        // Simulate leader crash by waiting for TTL expiry
        try {
            Thread.sleep(1200);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        assertThat(redisLeaderLock.tryAcquire(key, ownerB, 2000)).isTrue();
        assertThat(redisLeaderLock.release(key, ownerB)).isTrue();
    }

    @Test
    void simulateEndpointEnforcesAuthAndAdminRole() throws Exception {
        // 401 without token
        mockMvc.perform(post("/api/matches/demo/simulate"))
                .andExpect(status().isUnauthorized());

        // Sign up FAN -> 403 on simulate
        MvcResult signupRes = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"sim-fan-%s@example.com","password":"Password123!","name":"Sim Fan"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        String fanToken = objectMapper.readTree(signupRes.getResponse().getContentAsString()).get("token").asString();
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken))
                .andExpect(status().isForbidden());

        // Login ADMIN -> 200 returns newly created ball
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin@krikbuzz.test","password":"AdminPass123!"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String adminToken = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("token").asString();

        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("ball"))
                .andExpect(jsonPath("$.seq").value(1));

        // Unknown match -> 404 for ADMIN
        mockMvc.perform(post("/api/matches/nonexistent/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());
    }
}
