package com.krikbuzz.live.prediction;

import com.krikbuzz.live.prediction.PredictionDtos.LeaderboardEntryDto;
import com.krikbuzz.live.prediction.PredictionDtos.LeaderboardEvent;
import com.krikbuzz.live.realtime.MatchEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Idempotent prediction scorer. Guarantees each completed over (including mid-over innings
 * ends) is scored at most once across restarts and multiple instances via scored_overs PK.
 */
@Service
public class PredictionScoringService {

    private static final Logger log = LoggerFactory.getLogger(PredictionScoringService.class);

    private final JdbcTemplate jdbcTemplate;
    private final LeaderboardService leaderboardService;
    private final MatchEventPublisher eventPublisher;
    private final boolean recoveryEnabled;

    public PredictionScoringService(
            JdbcTemplate jdbcTemplate,
            LeaderboardService leaderboardService,
            MatchEventPublisher eventPublisher,
            @org.springframework.beans.factory.annotation.Value("${krikbuzz.predictions.recovery-enabled:true}") boolean recoveryEnabled
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.leaderboardService = leaderboardService;
        this.eventPublisher = eventPublisher;
        this.recoveryEnabled = recoveryEnabled;
    }

    /**
     * Scores all predictions for the given completed over (or mid-over innings end).
     * Returns {@code true} if newly scored by this call, {@code false} if already scored
     * or if the over had no bowled deliveries.
     */
    @Transactional
    public boolean scoreCompletedOver(String matchId, UUID runId, int innings, int overNum) {
        Integer ballCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM balls WHERE match_id = ? AND run_id = ? AND innings = ? AND over_num = ?",
                Integer.class,
                matchId, runId, innings, overNum
        );
        if (ballCount == null || ballCount == 0) {
            return false;
        }

        Integer actualRunsObj = jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(SUM(runs_bat + extras), 0)
                FROM balls
                WHERE match_id = ? AND run_id = ? AND innings = ? AND over_num = ?
                """,
                Integer.class,
                matchId, runId, innings, overNum
        );
        int actualRuns = actualRunsObj != null ? actualRunsObj : 0;
        PredictionBucket actualBucket = PredictionBucket.forRuns(actualRuns);

        int insertedMarker = jdbcTemplate.update(
                """
                INSERT INTO scored_overs (match_id, run_id, innings, over_num, actual_runs, actual_bucket, scored_at)
                VALUES (?, ?, ?, ?, ?, ?, NOW())
                ON CONFLICT (match_id, run_id, innings, over_num) DO NOTHING
                """,
                matchId, runId, innings, overNum, actualRuns, actualBucket.label()
        );
        if (insertedMarker == 0) {
            return false;
        }

        record PendingPrediction(UUID id, UUID userId, PredictionBucket bucket) {
        }
        List<PendingPrediction> pending = jdbcTemplate.query(
                """
                SELECT id, user_id, bucket
                FROM predictions
                WHERE match_id = ? AND run_id = ? AND innings = ? AND over_num = ?
                """,
                (rs, rowNum) -> new PendingPrediction(
                        UUID.fromString(rs.getString("id")),
                        UUID.fromString(rs.getString("user_id")),
                        PredictionBucket.fromLabel(rs.getString("bucket"))
                ),
                matchId, runId, innings, overNum
        );

        int scoredCount = 0;
        for (PendingPrediction p : pending) {
            int points = p.bucket().scoreAgainst(actualBucket);
            int insertedScore = jdbcTemplate.update(
                    """
                    INSERT INTO prediction_scores (
                        id, prediction_id, user_id, match_id, run_id, innings, over_num,
                        predicted_bucket, actual_runs, actual_bucket, points, scored_at
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())
                    ON CONFLICT (prediction_id) DO NOTHING
                    """,
                    UUID.randomUUID(), p.id(), p.userId(), matchId, runId, innings, overNum,
                    p.bucket().label(), actualRuns, actualBucket.label(), points
            );
            if (insertedScore > 0) {
                int exact = points == 10 ? 1 : 0;
                int adjacent = points == 3 ? 1 : 0;
                jdbcTemplate.update(
                        """
                        INSERT INTO user_scores (
                            match_id, user_id, total_points, exact_hits, adjacent_hits, predictions_scored, updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, 1, NOW())
                        ON CONFLICT (match_id, user_id) DO UPDATE SET
                            total_points = user_scores.total_points + EXCLUDED.total_points,
                            exact_hits = user_scores.exact_hits + EXCLUDED.exact_hits,
                            adjacent_hits = user_scores.adjacent_hits + EXCLUDED.adjacent_hits,
                            predictions_scored = user_scores.predictions_scored + 1,
                            updated_at = NOW()
                        """,
                        matchId, p.userId(), points, exact, adjacent
                );
                scoredCount++;
            }
        }

        if (scoredCount > 0) {
            List<LeaderboardEntryDto> entries = leaderboardService.queryEntries(matchId);
            eventPublisher.publishAfterCommit(matchId, LeaderboardEvent.of(matchId, entries));
            log.info("Scored {} prediction(s) for match '{}' run={} inn={} over={} (actualRuns={}, bucket={})",
                    scoredCount, matchId, runId, innings, overNum, actualRuns, actualBucket.label());
        }
        return true;
    }

    /**
     * Crash-recovery sweep: finds any completed over (6 legal balls, ended innings, or
     * superseded runId) that lacks a scored_overs marker and scores it idempotently.
     */
    @Scheduled(fixedDelayString = "${krikbuzz.predictions.recovery-interval-ms:15000}", initialDelay = 10000)
    public void recoverScheduled() {
        if (!recoveryEnabled) {
            return;
        }
        recoverUnscoredCompletedOvers();
    }

    public void recoverUnscoredCompletedOvers() {
        try {
            record OverKey(String matchId, UUID runId, int innings, int overNum) {
            }
            List<OverKey> unscored = jdbcTemplate.query(
                    """
                    WITH over_stats AS (
                        SELECT b.match_id, b.run_id, b.innings, b.over_num,
                               SUM(CASE WHEN b.is_legal THEN 1 ELSE 0 END) AS legal_balls,
                               SUM(CASE WHEN b.wicket THEN 1 ELSE 0 END) AS over_wickets
                        FROM balls b
                        GROUP BY b.match_id, b.run_id, b.innings, b.over_num
                    ),
                    innings_state AS (
                        SELECT match_id, run_id, innings,
                               SUM(CASE WHEN wicket THEN 1 ELSE 0 END) AS inn_wickets,
                               SUM(CASE WHEN is_legal THEN 1 ELSE 0 END) AS inn_legal_balls,
                               MAX(over_num) AS max_over
                        FROM balls
                        GROUP BY match_id, run_id, innings
                    )
                    SELECT o.match_id, o.run_id, o.innings, o.over_num
                    FROM over_stats o
                    JOIN matches m ON m.id = o.match_id
                    JOIN innings_state i
                      ON i.match_id = o.match_id AND i.run_id = o.run_id AND i.innings = o.innings
                    LEFT JOIN scored_overs s
                      ON s.match_id = o.match_id AND s.run_id = o.run_id
                     AND s.innings = o.innings AND s.over_num = o.over_num
                    WHERE s.match_id IS NULL
                      AND (
                          o.legal_balls >= 6
                          OR o.over_num < i.max_over
                          OR (o.run_id <> m.current_run_id)
                          OR (o.innings = 1 AND m.innings = 2)
                          OR i.inn_wickets >= 10
                          OR i.inn_legal_balls >= m.overs_limit * 6
                          OR (o.innings = 2 AND m.target_runs IS NOT NULL AND m.innings2_runs >= m.target_runs)
                      )
                    ORDER BY o.match_id, o.innings, o.over_num
                    """,
                    (rs, rowNum) -> new OverKey(
                            rs.getString("match_id"),
                            UUID.fromString(rs.getString("run_id")),
                            rs.getInt("innings"),
                            rs.getInt("over_num")
                    )
            );
            for (OverKey key : unscored) {
                scoreCompletedOver(key.matchId(), key.runId(), key.innings(), key.overNum());
            }
        } catch (Exception ex) {
            log.warn("Prediction recovery sweep skipped/failed: {}", ex.getMessage());
        }
    }
}
