package com.krikbuzz.live.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "krikbuzz.jwt.secret=test-only-jwt-signing-key-that-exceeds-32-bytes",
        "krikbuzz.admin.email=",
        "krikbuzz.admin.password=",
        "krikbuzz.simulator.enabled=false",
        "krikbuzz.realtime.redis-listener-enabled=false",
        "krikbuzz.predictions.recovery-enabled=false",
        "krikbuzz.ai.async-enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class SchemaMigrationIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void healthEndpointWorksWithDatabase() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void demoMatchAndRetentionSafeSchemaExist() {
        Integer demoCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM matches WHERE id = 'demo' AND is_demo = TRUE", Integer.class);
        assertThat(demoCount).isEqualTo(1);

        // Insert a past run, a ball, a user, a prediction, a prediction_score, and a user_score.
        UUID oldRunId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID predictionId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO match_runs (run_id, match_id, run_number, is_current) VALUES (?, 'demo', 999, FALSE)",
                oldRunId);
        jdbcTemplate.update(
                """
                INSERT INTO balls (id, match_id, run_id, seq, innings, over_num, ball_in_over,
                    batter, bowler, non_striker, runs_bat, extras, extra_type, wicket, is_legal, ball_timestamp)
                VALUES (?, 'demo', ?, 1, 1, 1, 1, 'Batter A', 'Bowler B', 'Batter C', 4, 0, 'NONE', FALSE, TRUE, NOW())
                """,
                UUID.randomUUID(), oldRunId);
        jdbcTemplate.update("UPDATE matches SET last_seq = 42 WHERE id = 'demo'");
        jdbcTemplate.update(
                "INSERT INTO users (id, email, password_hash, name, role) VALUES (?, ?, 'hash', 'Fan', 'FAN')",
                userId, "fan-" + userId + "@test.local");
        jdbcTemplate.update(
                "INSERT INTO predictions (id, user_id, match_id, run_id, innings, over_num, bucket) VALUES (?, ?, 'demo', ?, 1, 1, '6-10')",
                predictionId, userId, oldRunId);
        jdbcTemplate.update(
                """
                INSERT INTO prediction_scores (id, prediction_id, user_id, match_id, run_id, innings, over_num,
                    predicted_bucket, actual_runs, actual_bucket, points)
                VALUES (?, ?, ?, 'demo', ?, 1, 1, '6-10', 8, '6-10', 10)
                """,
                UUID.randomUUID(), predictionId, userId, oldRunId);
        jdbcTemplate.update(
                "INSERT INTO user_scores (match_id, user_id, total_points, exact_hits, predictions_scored) VALUES ('demo', ?, 10, 1, 1)",
                userId);

        // Prune old run: balls cascade away, while last_seq and user scores remain intact.
        jdbcTemplate.update("DELETE FROM match_runs WHERE run_id = ?", oldRunId);

        Integer remainingBalls = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM balls WHERE run_id = ?", Integer.class, oldRunId);
        Long lastSeq = jdbcTemplate.queryForObject(
                "SELECT last_seq FROM matches WHERE id = 'demo'", Long.class);
        Integer preservedScore = jdbcTemplate.queryForObject(
                "SELECT total_points FROM user_scores WHERE match_id = 'demo' AND user_id = ?", Integer.class, userId);

        assertThat(remainingBalls).isZero();
        assertThat(lastSeq).isEqualTo(42L);
        assertThat(preservedScore).isEqualTo(10);
    }
}
