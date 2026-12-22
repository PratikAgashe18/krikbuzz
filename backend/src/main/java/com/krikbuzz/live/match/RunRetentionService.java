package com.krikbuzz.live.match;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunRetentionService {

    private static final Logger log = LoggerFactory.getLogger(RunRetentionService.class);

    private final JdbcTemplate jdbcTemplate;

    public RunRetentionService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Keeps only the latest {@code retainCount} runs for the given match.
     * Never deletes the current run (is_current = TRUE), never resets matches.last_seq,
     * and never touches user prediction scores (decoupled schema FKs).
     */
    @Transactional
    public int pruneOldRuns(String matchId, int retainCount) {
        int safeRetain = Math.max(1, retainCount);
        int deleted = jdbcTemplate.update(
                """
                DELETE FROM match_runs
                WHERE match_id = ?
                  AND is_current = FALSE
                  AND run_id NOT IN (
                      SELECT run_id
                      FROM match_runs
                      WHERE match_id = ?
                      ORDER BY run_number DESC
                      LIMIT ?
                  )
                """,
                matchId, matchId, safeRetain
        );
        if (deleted > 0) {
            log.info("Pruned {} old run(s) for match '{}' (retaining latest {})", deleted, matchId, safeRetain);
        }
        return deleted;
    }
}
