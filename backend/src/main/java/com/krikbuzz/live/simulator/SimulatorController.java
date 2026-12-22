package com.krikbuzz.live.simulator;

import com.krikbuzz.live.match.MatchDtos.BallDto;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * ADMIN-only manual single-ball simulation step.
 * Executes synchronously through the same DB row-locked MatchBallService path as the
 * simulator leader, so it works on any instance and never starts a second simulator.
 */
@RestController
@RequestMapping("/api/matches")
public class SimulatorController {

    private final MatchBallService matchBallService;

    public SimulatorController(MatchBallService matchBallService) {
        this.matchBallService = matchBallService;
    }

    @PostMapping("/{id}/simulate")
    public BallDto simulateOneBall(@PathVariable String id) {
        return matchBallService.advanceOneBall(id);
    }
}
