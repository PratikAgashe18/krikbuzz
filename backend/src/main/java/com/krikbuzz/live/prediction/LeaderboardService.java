package com.krikbuzz.live.prediction;

import com.krikbuzz.live.match.MatchRepository;
import com.krikbuzz.live.prediction.PredictionDtos.LeaderboardEntryDto;
import com.krikbuzz.live.prediction.PredictionDtos.LeaderboardResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class LeaderboardService {

    private final JdbcTemplate jdbcTemplate;
    private final MatchRepository matchRepository;

    public LeaderboardService(JdbcTemplate jdbcTemplate, MatchRepository matchRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.matchRepository = matchRepository;
    }

    @Transactional(readOnly = true)
    public LeaderboardResponse getLeaderboard(String matchId) {
        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        return new LeaderboardResponse(matchId, queryEntries(matchId));
    }

    @Transactional(readOnly = true)
    public List<LeaderboardEntryDto> queryEntries(String matchId) {
        // Stable deterministic tie-breaking; emails are never selected or exposed.
        List<LeaderboardEntryDto> raw = jdbcTemplate.query(
                """
                SELECT us.user_id, u.name, us.total_points, us.exact_hits,
                       us.adjacent_hits, us.predictions_scored
                FROM user_scores us
                JOIN users u ON u.id = us.user_id
                WHERE us.match_id = ?
                ORDER BY us.total_points DESC,
                         us.exact_hits DESC,
                         us.adjacent_hits DESC,
                         us.predictions_scored ASC,
                         u.name ASC,
                         us.user_id ASC
                LIMIT 100
                """,
                (rs, rowNum) -> new LeaderboardEntryDto(
                        rowNum + 1,
                        UUID.fromString(rs.getString("user_id")),
                        rs.getString("name"),
                        rs.getInt("total_points"),
                        rs.getInt("exact_hits"),
                        rs.getInt("adjacent_hits"),
                        rs.getInt("predictions_scored")
                ),
                matchId
        );
        return new ArrayList<>(raw);
    }
}
