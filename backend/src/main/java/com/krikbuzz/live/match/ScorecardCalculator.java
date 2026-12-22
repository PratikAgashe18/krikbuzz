package com.krikbuzz.live.match;

import com.krikbuzz.live.match.MatchDtos.BatterStatDto;
import com.krikbuzz.live.match.MatchDtos.BowlerStatDto;
import com.krikbuzz.live.match.MatchDtos.ExtrasDto;
import com.krikbuzz.live.match.MatchDtos.InningsTotalsDto;
import com.krikbuzz.live.match.MatchDtos.ScorecardDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
        for (BallEntity ball : runBalls) {
            if (ball.getInnings() == 1) {
                innings1Balls.add(ball);
            } else {
                innings2Balls.add(ball);
            }
        }

        InningsTotalsDto inn1Totals = computeTotals(innings1Balls);
        int activeInnings = innings2Balls.isEmpty() ? 1 : 2;
        List<BallEntity> activeBalls = activeInnings == 1 ? innings1Balls : innings2Balls;

        int runs = 0;
        int wickets = 0;
        int legalBalls = 0;
        int wides = 0;
        int noBalls = 0;
        int byes = 0;
        int legByes = 0;

        Map<String, BatterAcc> batters = new LinkedHashMap<>();
        Map<String, BowlerAcc> bowlers = new LinkedHashMap<>();
        String currentStriker = null;
        int legalInCurrentOver = 0;

        for (BallEntity ball : activeBalls) {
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
                String dismissed = ball.getDismissedBatter() != null ? ball.getDismissedBatter() : ball.getBatter();
                batters.computeIfAbsent(dismissed, BatterAcc::new).out = true;
            }

            BowlerAcc bowler = bowlers.computeIfAbsent(ball.getBowler(), BowlerAcc::new);
            if (ball.isLegal()) {
                bowler.legalBalls++;
            }
            // Byes and leg-byes are NOT charged to the bowler.
            if (ball.getExtraType() == ExtraType.WIDE || ball.getExtraType() == ExtraType.NO_BALL) {
                bowler.runsConceded += totalBallRuns;
            } else if (ball.getExtraType() == ExtraType.NONE) {
                bowler.runsConceded += ball.getRunsBat();
            }
            if (ball.isWicket()) {
                bowler.wickets++;
            }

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

        Integer target = activeInnings == 2 ? inn1Totals.runs() + 1 : null;
        Integer requiredRuns = target != null ? Math.max(0, target - runs) : null;
        String oversDisplay = formatOvers(legalBalls);
        double runRate = computeRate(runs, legalBalls);

        final String onStrikeName = currentStriker;
        List<BatterStatDto> batterDtos = batters.values().stream()
                .map(b -> new BatterStatDto(
                        b.name,
                        b.runs,
                        b.ballsFaced,
                        b.fours,
                        b.sixes,
                        b.ballsFaced == 0 ? 0.0 : round2((b.runs * 100.0) / b.ballsFaced),
                        b.out,
                        !b.out && b.name.equals(onStrikeName)
                ))
                .toList();

        List<BowlerStatDto> bowlerDtos = bowlers.values().stream()
                .map(bw -> new BowlerStatDto(
                        bw.name,
                        formatOvers(bw.legalBalls),
                        bw.legalBalls,
                        bw.runsConceded,
                        bw.wickets,
                        computeRate(bw.runsConceded, bw.legalBalls)
                ))
                .toList();

        ExtrasDto extrasDto = new ExtrasDto(wides + noBalls + byes + legByes, wides, noBalls, byes, legByes);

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
                runs,
                wickets,
                legalBalls,
                oversDisplay,
                runRate,
                target,
                requiredRuns,
                extrasDto,
                batterDtos,
                bowlerDtos,
                inn1Totals,
                lastSeq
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

    private static final class BatterAcc {
        final String name;
        int runs;
        int ballsFaced;
        int fours;
        int sixes;
        boolean out;

        BatterAcc(String name) {
            this.name = name;
        }
    }

    private static final class BowlerAcc {
        final String name;
        int legalBalls;
        int runsConceded;
        int wickets;

        BowlerAcc(String name) {
            this.name = name;
        }
    }
}
