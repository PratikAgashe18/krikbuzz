package com.krikbuzz.live.match;

import com.krikbuzz.live.match.MatchDtos.BallDto;
import com.krikbuzz.live.match.MatchDtos.BallsResponse;
import com.krikbuzz.live.match.MatchDtos.FullScorecardDto;
import com.krikbuzz.live.match.MatchDtos.MatchSummaryDto;
import com.krikbuzz.live.match.MatchDtos.ScorecardDto;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class MatchService {

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;

    public MatchService(MatchRepository matchRepository, BallRepository ballRepository) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
    }

    @Transactional(readOnly = true)
    public List<MatchSummaryDto> listMatches() {
        return matchRepository.findAllByOrderByDemoDescIdAsc().stream()
                .map(MatchSummaryDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public BallsResponse getBallsSince(String matchId, long since) {
        if (since < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "since must be >= 0");
        }
        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        List<BallDto> balls = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, since).stream()
                .map(BallDto::from)
                .toList();
        return new BallsResponse(balls);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ScorecardDto getScorecard(String matchId) {
        MatchEntity match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));
        List<BallEntity> currentRunBalls = ballRepository.findByMatchIdAndRunIdOrderBySeqAsc(
                match.getId(), match.getCurrentRunId());
        return ScorecardCalculator.calculate(match, currentRunBalls);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FullScorecardDto getFullScorecard(String matchId) {
        MatchEntity match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));
        List<BallEntity> currentRunBalls = ballRepository.findByMatchIdAndRunIdOrderBySeqAsc(
                match.getId(), match.getCurrentRunId());
        return ScorecardCalculator.calculateFull(match, currentRunBalls);
    }
}
