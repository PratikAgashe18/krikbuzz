package com.krikbuzz.live.prediction;

import com.krikbuzz.live.auth.AuthenticatedUser;
import com.krikbuzz.live.prediction.PredictionDtos.CreatePredictionRequest;
import com.krikbuzz.live.prediction.PredictionDtos.LeaderboardResponse;
import com.krikbuzz.live.prediction.PredictionDtos.PredictionResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
public class PredictionController {

    private final PredictionService predictionService;
    private final LeaderboardService leaderboardService;

    public PredictionController(PredictionService predictionService, LeaderboardService leaderboardService) {
        this.predictionService = predictionService;
        this.leaderboardService = leaderboardService;
    }

    @PostMapping("/{id}/predictions")
    public ResponseEntity<PredictionResponse> createPrediction(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreatePredictionRequest request
    ) {
        PredictionResponse created = predictionService.createPrediction(id, user, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{id}/leaderboard")
    public LeaderboardResponse getLeaderboard(@PathVariable String id) {
        return leaderboardService.getLeaderboard(id);
    }
}
