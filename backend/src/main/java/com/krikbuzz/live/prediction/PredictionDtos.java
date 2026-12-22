package com.krikbuzz.live.prediction;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PredictionDtos {

    private PredictionDtos() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CreatePredictionRequest(
            @Min(value = 1, message = "innings must be 1 or 2")
            @Max(value = 2, message = "innings must be 1 or 2")
            int innings,

            @Min(value = 1, message = "over must be >= 1")
            int over,

            @NotBlank(message = "bucket is required (0-5, 6-10, or 11+)")
            String bucket
    ) {
    }

    public record PredictionResponse(
            UUID id,
            String matchId,
            UUID runId,
            UUID userId,
            int innings,
            int over,
            String bucket,
            Instant createdAt
    ) {
    }

    public record LeaderboardEntryDto(
            int rank,
            UUID userId,
            String name,
            int totalPoints,
            int exactHits,
            int adjacentHits,
            int predictionsScored
    ) {
    }

    public record LeaderboardResponse(
            String matchId,
            List<LeaderboardEntryDto> entries
    ) {
    }

    public record LeaderboardEvent(
            String type,
            String matchId,
            List<LeaderboardEntryDto> entries
    ) {
        public static LeaderboardEvent of(String matchId, List<LeaderboardEntryDto> entries) {
            return new LeaderboardEvent("leaderboard", matchId, entries);
        }
    }
}
