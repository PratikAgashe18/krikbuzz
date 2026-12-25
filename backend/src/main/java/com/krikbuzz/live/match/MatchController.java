package com.krikbuzz.live.match;

import com.krikbuzz.live.match.MatchDtos.BallsResponse;
import com.krikbuzz.live.match.MatchDtos.FullScorecardDto;
import com.krikbuzz.live.match.MatchDtos.MatchSummaryDto;
import com.krikbuzz.live.match.MatchDtos.ScorecardDto;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

    private final MatchService matchService;

    public MatchController(MatchService matchService) {
        this.matchService = matchService;
    }

    @GetMapping
    public List<MatchSummaryDto> listMatches() {
        return matchService.listMatches();
    }

    @GetMapping("/{id}/balls")
    public BallsResponse getBalls(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") long since
    ) {
        return matchService.getBallsSince(id, since);
    }

    @GetMapping("/{id}/scorecard")
    public ScorecardDto getScorecard(@PathVariable String id) {
        return matchService.getScorecard(id);
    }

    @GetMapping("/{id}/full-scorecard")
    public FullScorecardDto getFullScorecard(@PathVariable String id) {
        return matchService.getFullScorecard(id);
    }
}
