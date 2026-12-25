package com.krikbuzz.live.match;

import com.krikbuzz.live.match.MatchDtos.BatterStatDto;
import com.krikbuzz.live.match.MatchDtos.BowlerStatDto;
import com.krikbuzz.live.match.MatchDtos.ExtrasDto;
import com.krikbuzz.live.match.MatchDtos.FallOfWicketDto;
import com.krikbuzz.live.match.MatchDtos.FullBatterDto;
import com.krikbuzz.live.match.MatchDtos.FullBowlerDto;
import com.krikbuzz.live.match.MatchDtos.FullInningsDto;
import com.krikbuzz.live.match.MatchDtos.FullScorecardDto;
import com.krikbuzz.live.match.MatchDtos.InningsTotalsDto;
import com.krikbuzz.live.match.MatchDtos.ScorecardDto;
import com.krikbuzz.live.simulator.CricketEngine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ScorecardCalculator {

    private ScorecardCalculator() {
    }

    public static ScorecardDto calculate(MatchEntity match, List<BallEntity> runBalls) {
        long lastSeq = runBalls.isEmpty()
                ? match.getLastSeq()
                : runBalls.get(runBalls.size() - 1).getSeq();

        List<BallEntity> innings1Balls = new ArrayList<>();
        List<BallEntity> innings2Balls = new ArrayList<>();
        splitInnings(runBalls, innings1Balls, innings2Balls);

        InningsTotalsDto inn1Totals = computeTotals(innings1Balls);
        int activeInnings = innings2Balls.isEmpty() ? 1 : 2;
        List<BallEntity> activeBalls = activeInnings == 1 ? innings1Balls : innings2Balls;

        InningsResult active = computeInnings(
                activeInnings,
                activeInnings == 1 ? match.getTeamA() : match.getTeamB(),
                activeInnings == 1 ? match.getTeamB() : match.getTeamA(),
                activeBalls,
                List.of()
        );

        Integer target = activeInnings == 2 ? inn1Totals.runs() + 1 : null;
        Integer requiredRuns = target != null ? Math.max(0, target - active.runs) : null;

        List<BatterStatDto> batterDtos = active.batters.stream()
                .map(b -> new BatterStatDto(
                        b.name(), b.runs(), b.ballsFaced(), b.fours(), b.sixes(),
                        b.strikeRate(), b.out(), b.onStrike()
                ))
                .toList();

        List<BowlerStatDto> bowlerDtos = active.bowlers.stream()
                .map(bw -> new BowlerStatDto(
                        bw.name(), bw.overs(), bw.legalBalls(), bw.runsConceded(),
                        bw.wickets(), bw.economy()
                ))
                .toList();

        return new ScorecardDto(
                match.getId(),
                match.getTitle(),
                match.getTeamA(),
                match.getTeamB(),
                match.getCurrentRunId(),
                match.getRunNumber(),
                match.getStatus().name(),
                activeInnings,
                match.getOversLimit(),
                active.runs,
                active.wickets,
                active.legalBalls,
                active.oversDisplay,
                active.runRate,
                target,
                requiredRuns,
                active.extras,
                batterDtos,
                bowlerDtos,
                inn1Totals,
                lastSeq
        );
    }

    public static FullScorecardDto calculateFull(MatchEntity match, List<BallEntity> runBalls) {
        List<String> inn1Roster = match.isDemo() ? CricketEngine.TEAM_A_BATTERS : List.of();
        List<String> inn2Roster = match.isDemo() ? CricketEngine.TEAM_B_BATTERS : List.of();
        return calculateFull(match, runBalls, inn1Roster, inn2Roster);
    }

    public static FullScorecardDto calculateFull(
            MatchEntity match,
            List<BallEntity> runBalls,
            List<String> innings1Roster,
            List<String> innings2Roster
    ) {
        long lastSeq = runBalls.isEmpty()
                ? match.getLastSeq()
                : runBalls.get(runBalls.size() - 1).getSeq();

        List<BallEntity> innings1Balls = new ArrayList<>();
        List<BallEntity> innings2Balls = new ArrayList<>();
        splitInnings(runBalls, innings1Balls, innings2Balls);

        FullInningsDto inn1 = computeInnings(
                1, match.getTeamA(), match.getTeamB(), innings1Balls, innings1Roster
        ).toFullDto();
        FullInningsDto inn2 = computeInnings(
                2, match.getTeamB(), match.getTeamA(), innings2Balls, innings2Roster
        ).toFullDto();

        int activeInnings = innings2Balls.isEmpty() ? 1 : 2;
        boolean inn1Finished = activeInnings == 2
                || match.getInnings() == 2
                || inn1.wickets() >= 10
                || inn1.legalBalls() >= match.getOversLimit() * 6
                || match.getTargetRuns() != null;
        Integer target = inn1Finished ? inn1.runs() + 1 : null;

        return new FullScorecardDto(
                match.getId(),
                match.getTitle(),
                match.getTeamA(),
                match.getTeamB(),
                match.getCurrentRunId(),
                match.getRunNumber(),
                match.getStatus().name(),
                match.getOversLimit(),
                activeInnings,
                target,
                lastSeq,
                inn1,
                inn2
        );
    }

    private static void splitInnings(
            List<BallEntity> runBalls,
            List<BallEntity> innings1Balls,
            List<BallEntity> innings2Balls
    ) {
        for (BallEntity ball : runBalls) {
            if (ball.getInnings() == 1) {
                innings1Balls.add(ball);
            } else {
                innings2Balls.add(ball);
            }
        }
    }

    private static InningsResult computeInnings(
            int inningsNum,
            String battingTeam,
            String bowlingTeam,
            List<BallEntity> balls,
            List<String> knownRoster
    ) {
        int runs = 0;
        int wickets = 0;
        int legalBalls = 0;
        int wides = 0;
        int noBalls = 0;
        int byes = 0;
        int legByes = 0;

        Map<String, BatterAcc> batters = new LinkedHashMap<>();
        Map<String, BowlerAcc> bowlers = new LinkedHashMap<>();
        Map<Integer, OverAcc> overs = new LinkedHashMap<>();
        List<FallOfWicketDto> fallOfWickets = new ArrayList<>();

        String currentStriker = null;
        int legalInCurrentOver = 0;

        for (BallEntity ball : balls) {
            int totalBallRuns = ball.getRunsBat() + ball.getExtras();
            runs += totalBallRuns;
            if (ball.isWicket()) {
                wickets++;
            }
            if (ball.isLegal()) {
                legalBalls++;
                legalInCurrentOver++;
            }

            switch (ball.getExtraType()) {
                case WIDE -> wides += ball.getExtras();
                case NO_BALL -> noBalls += ball.getExtras();
                case BYE -> byes += ball.getExtras();
                case LEG_BYE -> legByes += ball.getExtras();
                case NONE -> {
                }
            }

            BatterAcc batter = batters.computeIfAbsent(ball.getBatter(), BatterAcc::new);
            batters.computeIfAbsent(ball.getNonStriker(), BatterAcc::new);
            if (ball.getExtraType() != ExtraType.WIDE) {
                batter.ballsFaced++;
            }
            if (ball.getExtraType() == ExtraType.NONE || ball.getExtraType() == ExtraType.NO_BALL) {
                batter.runs += ball.getRunsBat();
                if (ball.getRunsBat() == 4) {
                    batter.fours++;
                } else if (ball.getRunsBat() == 6) {
                    batter.sixes++;
                }
            }
            if (ball.isWicket()) {
                String dismissed = (ball.getDismissedBatter() != null && !ball.getDismissedBatter().isBlank())
                        ? ball.getDismissedBatter().trim()
                        : ball.getBatter();
                String rawWicketType = (ball.getWicketType() != null && !ball.getWicketType().isBlank())
                        ? ball.getWicketType().trim()
                        : null;
                BatterAcc outBatter = batters.computeIfAbsent(dismissed, BatterAcc::new);
                outBatter.out = true;
                // Only use stored wicket type; never invent catcher/fielder details.
                outBatter.dismissal = rawWicketType != null
                        ? rawWicketType.toLowerCase(Locale.ROOT)
                        : "out";

                fallOfWickets.add(new FallOfWicketDto(
                        wickets,
                        runs,
                        formatOvers(legalBalls),
                        dismissed,
                        rawWicketType
                ));
            }

            // Byes and leg-byes are NOT charged to the bowler.
            int bowlerChargedRuns = switch (ball.getExtraType()) {
                case WIDE, NO_BALL -> totalBallRuns;
                case NONE -> ball.getRunsBat();
                case BYE, LEG_BYE -> 0;
            };

            BowlerAcc bowler = bowlers.computeIfAbsent(ball.getBowler(), BowlerAcc::new);
            if (ball.isLegal()) {
                bowler.legalBalls++;
            }
            bowler.runsConceded += bowlerChargedRuns;
            if (ball.isWicket()) {
                bowler.wickets++;
            }

            // Track per-over stats to compute maidens strictly under cricket laws:
            // completed over (6 legal balls), same bowler, and 0 bowler-charged runs.
            OverAcc overAcc = overs.computeIfAbsent(ball.getOverNum(), k -> new OverAcc(ball.getBowler()));
            if (!overAcc.bowlerName.equals(ball.getBowler())) {
                overAcc.mixedBowler = true;
            }
            if (ball.isLegal()) {
                overAcc.legalBalls++;
            }
            overAcc.bowlerRuns += bowlerChargedRuns;

            // Track strike after this delivery for display.
            String striker = ball.getBatter();
            String nonStriker = ball.getNonStriker();
            int strikeRuns = switch (ball.getExtraType()) {
                case NONE, NO_BALL -> ball.getRunsBat();
                case BYE, LEG_BYE -> ball.getExtras();
                case WIDE -> Math.max(0, ball.getExtras() - 1);
            };
            if (strikeRuns % 2 == 1) {
                String tmp = striker;
                striker = nonStriker;
                nonStriker = tmp;
            }
            if (legalInCurrentOver == 6) {
                String tmp = striker;
                striker = nonStriker;
                nonStriker = tmp;
                legalInCurrentOver = 0;
            }
            currentStriker = striker;
        }

        for (OverAcc overAcc : overs.values()) {
            if (!overAcc.mixedBowler && overAcc.legalBalls == 6 && overAcc.bowlerRuns == 0) {
                BowlerAcc bowler = bowlers.get(overAcc.bowlerName);
                if (bowler != null) {
                    bowler.maidens++;
                }
            }
        }

        final String onStrikeName = currentStriker;
        List<FullBatterDto> batterDtos = batters.values().stream()
                .map(b -> new FullBatterDto(
                        b.name,
                        b.runs,
                        b.ballsFaced,
                        b.fours,
                        b.sixes,
                        b.ballsFaced == 0 ? 0.0 : round2((b.runs * 100.0) / b.ballsFaced),
                        b.out,
                        !b.out && b.name.equals(onStrikeName),
                        b.out ? (b.dismissal != null ? b.dismissal : "out") : "not out"
                ))
                .toList();

        List<FullBowlerDto> bowlerDtos = bowlers.values().stream()
                .map(bw -> new FullBowlerDto(
                        bw.name,
                        formatOvers(bw.legalBalls),
                        bw.legalBalls,
                        bw.maidens,
                        bw.runsConceded,
                        bw.wickets,
                        computeRate(bw.runsConceded, bw.legalBalls)
                ))
                .toList();

        List<String> yetToBat = knownRoster == null || knownRoster.isEmpty()
                ? List.of()
                : knownRoster.stream()
                        .filter(name -> !batters.containsKey(name))
                        .toList();

        ExtrasDto extrasDto = new ExtrasDto(wides + noBalls + byes + legByes, wides, noBalls, byes, legByes);

        return new InningsResult(
                inningsNum,
                !balls.isEmpty(),
                battingTeam,
                bowlingTeam,
                runs,
                wickets,
                legalBalls,
                formatOvers(legalBalls),
                computeRate(runs, legalBalls),
                extrasDto,
                batterDtos,
                yetToBat,
                bowlerDtos,
                List.copyOf(fallOfWickets)
        );
    }

    public static InningsTotalsDto computeTotals(List<BallEntity> balls) {
        int runs = 0;
        int wickets = 0;
        int legal = 0;
        for (BallEntity b : balls) {
            runs += b.getRunsBat() + b.getExtras();
            if (b.isWicket()) {
                wickets++;
            }
            if (b.isLegal()) {
                legal++;
            }
        }
        return new InningsTotalsDto(runs, wickets, legal, formatOvers(legal));
    }

    public static String formatOvers(int legalBalls) {
        return (legalBalls / 6) + "." + (legalBalls % 6);
    }

    public static double computeRate(int runs, int legalBalls) {
        if (legalBalls <= 0) {
            return 0.0;
        }
        return round2((runs * 6.0) / legalBalls);
    }

    private static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private record InningsResult(
            int innings,
            boolean started,
            String battingTeam,
            String bowlingTeam,
            int runs,
            int wickets,
            int legalBalls,
            String oversDisplay,
            double runRate,
            ExtrasDto extras,
            List<FullBatterDto> batters,
            List<String> yetToBat,
            List<FullBowlerDto> bowlers,
            List<FallOfWicketDto> fallOfWickets
    ) {
        FullInningsDto toFullDto() {
            return new FullInningsDto(
                    innings, started, battingTeam, bowlingTeam, runs, wickets, legalBalls,
                    oversDisplay, runRate, extras, batters, yetToBat, bowlers, fallOfWickets
            );
        }
    }

    private static final class BatterAcc {
        final String name;
        int runs;
        int ballsFaced;
        int fours;
        int sixes;
        boolean out;
        String dismissal;

        BatterAcc(String name) {
            this.name = name;
        }
    }

    private static final class BowlerAcc {
        final String name;
        int legalBalls;
        int maidens;
        int runsConceded;
        int wickets;

        BowlerAcc(String name) {
            this.name = name;
        }
    }

    private static final class OverAcc {
        final String bowlerName;
        int legalBalls;
        int bowlerRuns;
        boolean mixedBowler;

        OverAcc(String bowlerName) {
            this.bowlerName = bowlerName;
        }
    }
}
