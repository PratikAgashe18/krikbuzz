package com.krikbuzz.live.match;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class MatchDtos {

    private MatchDtos() {
    }

    public record MatchSummaryDto(
            String id,
            String title,
            String teamA,
            String teamB,
            String status,
            int oversLimit,
            UUID runId,
            long runNumber,
            long lastSeq,
            int innings,
            int currentOver,
            int ballInOver,
            Integer target,
            int innings1Runs,
            int innings1Wickets,
            int innings1Balls,
            int innings2Runs,
            int innings2Wickets,
            int innings2Balls,
            boolean demo,
            Instant updatedAt
    ) {
        public static MatchSummaryDto from(MatchEntity m) {
            return new MatchSummaryDto(
                    m.getId(),
                    m.getTitle(),
                    m.getTeamA(),
                    m.getTeamB(),
                    m.getStatus().name(),
                    m.getOversLimit(),
                    m.getCurrentRunId(),
                    m.getRunNumber(),
                    m.getLastSeq(),
                    m.getInnings(),
                    m.getCurrentOver(),
                    m.getBallInOver(),
                    m.getTargetRuns(),
                    m.getInnings1Runs(),
                    m.getInnings1Wickets(),
                    m.getInnings1Balls(),
                    m.getInnings2Runs(),
                    m.getInnings2Wickets(),
                    m.getInnings2Balls(),
                    m.isDemo(),
                    m.getUpdatedAt()
            );
        }
    }

    public record BallDto(
            String type,
            String matchId,
            UUID runId,
            long seq,
            int innings,
            int over,
            int ballInOver,
            String batter,
            String bowler,
            String nonStriker,
            int runsBat,
            int extras,
            String extraType,
            boolean wicket,
            boolean isLegal,
            Instant timestamp
    ) {
        public static BallDto from(BallEntity b) {
            return new BallDto(
                    "ball",
                    b.getMatchId(),
                    b.getRunId(),
                    b.getSeq(),
                    b.getInnings(),
                    b.getOverNum(),
                    b.getBallInOver(),
                    b.getBatter(),
                    b.getBowler(),
                    b.getNonStriker(),
                    b.getRunsBat(),
                    b.getExtras(),
                    b.getExtraType().name(),
                    b.isWicket(),
                    b.isLegal(),
                    b.getBallTimestamp()
            );
        }
    }

    public record BallsResponse(List<BallDto> balls) {
    }

    public record ExtrasDto(
            int total,
            int wides,
            int noBalls,
            int byes,
            int legByes
    ) {
    }

    public record BatterStatDto(
            String name,
            int runs,
            int ballsFaced,
            int fours,
            int sixes,
            double strikeRate,
            boolean out,
            boolean onStrike
    ) {
    }

    public record BowlerStatDto(
            String name,
            String overs,
            int legalBalls,
            int runsConceded,
            int wickets,
            double economy
    ) {
    }

    public record InningsTotalsDto(
            int runs,
            int wickets,
            int legalBalls,
            String overs
    ) {
    }

    public record ScorecardDto(
            String matchId,
            String title,
            String teamA,
            String teamB,
            UUID runId,
            long runNumber,
            String status,
            int innings,
            int oversLimit,
            int runs,
            int wickets,
            int legalBalls,
            String overs,
            double runRate,
            Integer target,
            Integer requiredRuns,
            ExtrasDto extras,
            List<BatterStatDto> batters,
            List<BowlerStatDto> bowlers,
            InningsTotalsDto innings1,
            long lastSeq
    ) {
    }

    public record FullBatterDto(
            String name,
            int runs,
            int ballsFaced,
            int fours,
            int sixes,
            double strikeRate,
            boolean out,
            boolean onStrike,
            String dismissal
    ) {
    }

    public record FullBowlerDto(
            String name,
            String overs,
            int legalBalls,
            int maidens,
            int runsConceded,
            int wickets,
            double economy
    ) {
    }

    public record FallOfWicketDto(
            int wicketNumber,
            int score,
            String over,
            String batter,
            String wicketType
    ) {
    }

    public record FullInningsDto(
            int innings,
            boolean started,
            String battingTeam,
            String bowlingTeam,
            int runs,
            int wickets,
            int legalBalls,
            String overs,
            double runRate,
            ExtrasDto extras,
            List<FullBatterDto> batters,
            List<String> yetToBat,
            List<FullBowlerDto> bowlers,
            List<FallOfWicketDto> fallOfWickets
    ) {
    }

    public record FullScorecardDto(
            String matchId,
            String title,
            String teamA,
            String teamB,
            UUID runId,
            long runNumber,
            String status,
            int oversLimit,
            int activeInnings,
            Integer target,
            long lastSeq,
            FullInningsDto innings1,
            FullInningsDto innings2
    ) {
    }
}
