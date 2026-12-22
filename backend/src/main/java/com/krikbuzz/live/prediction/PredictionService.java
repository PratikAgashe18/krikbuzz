package com.krikbuzz.live.prediction;

import com.krikbuzz.live.auth.AuthenticatedUser;
import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.MatchRepository;
import com.krikbuzz.live.prediction.OpenOverResolver.OpenOver;
import com.krikbuzz.live.prediction.PredictionDtos.CreatePredictionRequest;
import com.krikbuzz.live.prediction.PredictionDtos.PredictionResponse;
import com.krikbuzz.live.simulator.CricketEngine;
import com.krikbuzz.live.simulator.CricketEngine.BallInput;
import com.krikbuzz.live.simulator.CricketEngine.State;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PredictionService {

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final JdbcTemplate jdbcTemplate;

    public PredictionService(
            MatchRepository matchRepository,
            BallRepository ballRepository,
            JdbcTemplate jdbcTemplate
    ) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public PredictionResponse createPrediction(String matchId, AuthenticatedUser user, CreatePredictionRequest req) {
        PredictionBucket bucket = PredictionBucket.fromLabel(req.bucket());

        // Lock the exact same matches row as MatchBallService so prediction locking is
        // linearizable with ball creation across multiple app instances.
        MatchEntity match = matchRepository.findByIdForUpdate(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));

        List<BallEntity> currentRunBalls = ballRepository.findByMatchIdAndRunIdOrderBySeqAsc(
                match.getId(), match.getCurrentRunId());
        List<BallInput> inputs = currentRunBalls.stream()
                .map(b -> new BallInput(
                        b.getInnings(), b.getOverNum(), b.getBallInOver(),
                        b.getBatter(), b.getBowler(), b.getNonStriker(),
                        b.getRunsBat(), b.getExtras(), b.getExtraType(),
                        b.isWicket(), b.getDismissedBatter(), b.isLegal()
                ))
                .toList();

        State state = CricketEngine.reconstructState(match.getOversLimit(), inputs);
        Optional<OpenOver> openOpt = OpenOverResolver.resolve(state);
        if (openOpt.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No over is currently open for predictions on this match");
        }
        OpenOver open = openOpt.get();
        if (req.innings() != open.innings() || req.over() != open.over()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only innings %d over %d is currently open for predictions".formatted(open.innings(), open.over()));
        }

        UUID predictionId = UUID.randomUUID();
        Instant now = Instant.now();
        try {
            int inserted = jdbcTemplate.update(
                    """
                    INSERT INTO predictions (id, user_id, match_id, run_id, innings, over_num, bucket, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (user_id, match_id, run_id, innings, over_num) DO NOTHING
                    """,
                    predictionId, user.id(), match.getId(), match.getCurrentRunId(),
                    req.innings(), req.over(), bucket.label(), java.sql.Timestamp.from(now)
            );
            if (inserted == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "You have already predicted innings %d over %d".formatted(req.innings(), req.over()));
            }
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "You have already predicted innings %d over %d".formatted(req.innings(), req.over()));
        }

        return new PredictionResponse(
                predictionId,
                match.getId(),
                match.getCurrentRunId(),
                user.id(),
                req.innings(),
                req.over(),
                bucket.label(),
                now
        );
    }
}
