package com.krikbuzz.live.simulator;

import com.krikbuzz.live.match.ExtraType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * Pure Java cricket match simulation engine with zero Spring/DB dependencies.
 * <p>
 * Over numbering starts at 1. {@code ballInOver} is the 1-indexed delivery sequence within
 * the current over counting ALL deliveries (legal and illegal — e.g., legal 1, wide 2, legal 3),
 * while the over ends strictly after 6 legal balls.
 */
public final class CricketEngine {

    public static final List<String> TEAM_A_BATTERS = List.of(
            "Aarav Sharma", "Rohan Deshmukh", "Vikram Nair", "Kabir Mehta",
            "Siddharth Verma", "Devansh Patel", "Arjun Kulkarni", "Pranav Iyer",
            "Karan Joshi", "Nikhil Rao", "Harsh Malhotra"
    );

    public static final List<String> TEAM_A_BOWLERS = List.of(
            "Harsh Malhotra", "Nikhil Rao", "Karan Joshi", "Pranav Iyer", "Arjun Kulkarni"
    );

    public static final List<String> TEAM_B_BATTERS = List.of(
            "Ishaan Reddy", "Advait Menon", "Rishabh Kapoor", "Tanmay Gupta",
            "Yashwant Singh", "Aditya Bhat", "Dhruv Saxena", "Mohit Chawla",
            "Varun Shetty", "Sameer Khan", "Omkar Pawar"
    );

    public static final List<String> TEAM_B_BOWLERS = List.of(
            "Omkar Pawar", "Sameer Khan", "Varun Shetty", "Mohit Chawla", "Dhruv Saxena"
    );

    private static final List<String> WICKET_TYPES = List.of("BOWLED", "CAUGHT", "LBW", "STUMPED");

    private CricketEngine() {
    }

    public record BallInput(
            int innings,
            int over,
            int ballInOver,
            String batter,
            String bowler,
            String nonStriker,
            int runsBat,
            int extras,
            ExtraType extraType,
            boolean wicket,
            String dismissedBatter,
            boolean isLegal
    ) {
    }

    public record GeneratedBall(
            int innings,
            int over,
            int ballInOver,
            String batter,
            String bowler,
            String nonStriker,
            int runsBat,
            int extras,
            ExtraType extraType,
            boolean wicket,
            String wicketType,
            String dismissedBatter,
            boolean isLegal
    ) {
    }

    public record State(
            int oversLimit,
            int innings,
            int currentOver,
            int ballInOver,
            int legalBallsInOver,
            int innings1Runs,
            int innings1Wickets,
            int innings1Balls,
            int innings2Runs,
            int innings2Wickets,
            int innings2Balls,
            Integer targetRuns,
            String striker,
            String nonStriker,
            String currentBowler,
            String lastOverBowler,
            Set<String> usedBatters,
            Map<String, Integer> bowlerOversCompleted,
            boolean inningsEnded,
            boolean matchEnded
    ) {
    }

    public record StepResult(
            GeneratedBall ball,
            State nextState,
            boolean startedInnings2
    ) {
    }

    public static int maxOversPerBowler(int oversLimit) {
        return Math.max(1, (int) Math.ceil(oversLimit / 5.0));
    }

    public static State initialState(int oversLimit) {
        Set<String> used = new HashSet<>();
        used.add(TEAM_A_BATTERS.get(0));
        used.add(TEAM_A_BATTERS.get(1));
        return new State(
                oversLimit, 1, 1, 0, 0,
                0, 0, 0, 0, 0, 0, null,
                TEAM_A_BATTERS.get(0), TEAM_A_BATTERS.get(1),
                null, null, used, Map.of(), false, false
        );
    }

    public static State startInnings2(State finishedInnings1) {
        Set<String> used = new HashSet<>();
        used.add(TEAM_B_BATTERS.get(0));
        used.add(TEAM_B_BATTERS.get(1));
        return new State(
                finishedInnings1.oversLimit(),
                2, 1, 0, 0,
                finishedInnings1.innings1Runs(),
                finishedInnings1.innings1Wickets(),
                finishedInnings1.innings1Balls(),
                0, 0, 0,
                finishedInnings1.innings1Runs() + 1,
                TEAM_B_BATTERS.get(0), TEAM_B_BATTERS.get(1),
                null, null, used, Map.of(), false, false
        );
    }

    /**
     * Reconstructs exact simulation state strictly from stored balls of the current run.
     */
    public static State reconstructState(int oversLimit, List<BallInput> currentRunBalls) {
        if (currentRunBalls == null || currentRunBalls.isEmpty()) {
            return initialState(oversLimit);
        }

        State state = initialState(oversLimit);
        for (BallInput ball : currentRunBalls) {
            if (ball.innings() == 2 && state.innings() == 1) {
                state = startInnings2(state);
            }
            state = applyBall(state, ball);
        }
        return state;
    }

    public static StepResult nextDelivery(State currentState, RandomGenerator random) {
        boolean startedInnings2 = false;
        State state = currentState;

        if (state.matchEnded()) {
            throw new IllegalStateException("Match run has already ended; start a new run first");
        }
        if (state.innings() == 1 && state.inningsEnded()) {
            state = startInnings2(state);
            startedInnings2 = true;
        }

        String bowler = state.currentBowler();
        if (bowler == null || state.legalBallsInOver() == 0 && state.ballInOver() == 0) {
            int remainingOvers = Math.max(1, state.oversLimit() - state.currentOver() + 1);
            bowler = chooseNextBowler(
                    state.innings(),
                    state.oversLimit(),
                    remainingOvers,
                    state.lastOverBowler(),
                    state.bowlerOversCompleted(),
                    random
            );
        }

        int nextOver = state.currentOver();
        int nextBallInOver = state.ballInOver() + 1;

        Outcome outcome = rollOutcome(random);
        String wicketType = outcome.wicket()
                ? WICKET_TYPES.get(random.nextInt(WICKET_TYPES.size()))
                : null;
        String dismissedBatter = outcome.wicket() ? state.striker() : null;

        GeneratedBall generated = new GeneratedBall(
                state.innings(),
                nextOver,
                nextBallInOver,
                state.striker(),
                bowler,
                state.nonStriker(),
                outcome.runsBat(),
                outcome.extras(),
                outcome.extraType(),
                outcome.wicket(),
                wicketType,
                dismissedBatter,
                outcome.extraType().isLegalDelivery()
        );

        State nextState = applyBall(
                state,
                new BallInput(
                        generated.innings(),
                        generated.over(),
                        generated.ballInOver(),
                        generated.batter(),
                        generated.bowler(),
                        generated.nonStriker(),
                        generated.runsBat(),
                        generated.extras(),
                        generated.extraType(),
                        generated.wicket(),
                        generated.dismissedBatter(),
                        generated.isLegal()
                )
        );

        return new StepResult(generated, nextState, startedInnings2);
    }

    public static State applyBall(State state, BallInput ball) {
        int inn1Runs = state.innings1Runs();
        int inn1Wickets = state.innings1Wickets();
        int inn1Balls = state.innings1Balls();
        int inn2Runs = state.innings2Runs();
        int inn2Wickets = state.innings2Wickets();
        int inn2Balls = state.innings2Balls();

        int totalRuns = ball.runsBat() + ball.extras();
        if (ball.innings() == 1) {
            inn1Runs += totalRuns;
            if (ball.wicket()) inn1Wickets++;
            if (ball.isLegal()) inn1Balls++;
        } else {
            inn2Runs += totalRuns;
            if (ball.wicket()) inn2Wickets++;
            if (ball.isLegal()) inn2Balls++;
        }

        int currentWickets = ball.innings() == 1 ? inn1Wickets : inn2Wickets;
        int currentLegalBalls = ball.innings() == 1 ? inn1Balls : inn2Balls;
        Integer target = ball.innings() == 2 ? (state.targetRuns() != null ? state.targetRuns() : inn1Runs + 1) : null;

        boolean inningsEnded = currentWickets >= 10
                || currentLegalBalls >= state.oversLimit() * 6
                || (ball.innings() == 2 && inn2Runs >= target);
        boolean matchEnded = ball.innings() == 2 && inningsEnded;

        Set<String> used = new HashSet<>(state.usedBatters());
        used.add(ball.batter());
        used.add(ball.nonStriker());

        String striker = ball.batter();
        String nonStriker = ball.nonStriker();

        if (ball.wicket() && !inningsEnded) {
            String nextBatter = pickNextBatter(ball.innings(), used);
            used.add(nextBatter);
            striker = nextBatter;
        }

        int strikeRuns = switch (ball.extraType()) {
            case NONE, NO_BALL -> ball.runsBat();
            case BYE, LEG_BYE -> ball.extras();
            case WIDE -> Math.max(0, ball.extras() - 1);
        };
        if (strikeRuns % 2 == 1) {
            String tmp = striker;
            striker = nonStriker;
            nonStriker = tmp;
        }

        int nextOver = ball.over();
        int nextBallInOver = ball.ballInOver();
        int legalInOver = state.legalBallsInOver() + (ball.isLegal() ? 1 : 0);
        String nextBowler = ball.bowler();
        String lastOverBowler = state.lastOverBowler();
        Map<String, Integer> bowlerOvers = state.bowlerOversCompleted();

        if (legalInOver >= 6) {
            Map<String, Integer> updatedOvers = new HashMap<>(bowlerOvers);
            updatedOvers.merge(ball.bowler(), 1, Integer::sum);
            bowlerOvers = Map.copyOf(updatedOvers);
            if (!inningsEnded) {
                // End of over: rotate strike, advance over, forbid same bowler consecutively.
                String tmp = striker;
                striker = nonStriker;
                nonStriker = tmp;
                lastOverBowler = ball.bowler();
                nextBowler = null;
                nextOver = ball.over() + 1;
                nextBallInOver = 0;
                legalInOver = 0;
            }
        }

        return new State(
                state.oversLimit(),
                ball.innings(),
                nextOver,
                nextBallInOver,
                legalInOver,
                inn1Runs,
                inn1Wickets,
                inn1Balls,
                inn2Runs,
                inn2Wickets,
                inn2Balls,
                target,
                striker,
                nonStriker,
                nextBowler,
                lastOverBowler,
                used,
                bowlerOvers,
                inningsEnded,
                matchEnded
        );
    }

    public static String chooseNextBowler(
            int innings,
            int oversLimit,
            int remainingOvers,
            String lastOverBowler,
            Map<String, Integer> bowlerOversCompleted,
            RandomGenerator random
    ) {
        List<String> pool = innings == 1 ? TEAM_B_BOWLERS : TEAM_A_BOWLERS;
        int maxOvers = maxOversPerBowler(oversLimit);

        List<String> eligible = new ArrayList<>();
        int maxRemainingQuota = 0;
        for (String bowler : pool) {
            if (bowler.equals(lastOverBowler)) {
                continue;
            }
            int bowled = bowlerOversCompleted.getOrDefault(bowler, 0);
            int left = maxOvers - bowled;
            if (left > 0) {
                eligible.add(bowler);
                if (left > maxRemainingQuota) {
                    maxRemainingQuota = left;
                }
            }
        }

        // Safe fallback only if reconstructing a legacy in-progress innings whose history
        // predated the per-bowler limit.
        if (eligible.isEmpty()) {
            for (String bowler : pool) {
                if (!bowler.equals(lastOverBowler)) {
                    eligible.add(bowler);
                }
            }
            return eligible.get(random.nextInt(eligible.size()));
        }

        // Prevent pigeonhole deadlocks near the end of an innings: if any eligible bowler
        // has remaining quota >= ceil(remainingOvers / 2), pick from those highest-quota
        // bowlers so they are never stranded with 2+ overs left and unable to bowl back-to-back.
        int urgentThreshold = (remainingOvers + 1) / 2;
        if (maxRemainingQuota >= urgentThreshold) {
            List<String> urgent = new ArrayList<>();
            for (String bowler : eligible) {
                int left = maxOvers - bowlerOversCompleted.getOrDefault(bowler, 0);
                if (left == maxRemainingQuota) {
                    urgent.add(bowler);
                }
            }
            return urgent.get(random.nextInt(urgent.size()));
        }

        return eligible.get(random.nextInt(eligible.size()));
    }

    private static String pickNextBatter(int innings, Set<String> usedBatters) {
        List<String> order = innings == 1 ? TEAM_A_BATTERS : TEAM_B_BATTERS;
        for (String batter : order) {
            if (!usedBatters.contains(batter)) {
                return batter;
            }
        }
        return order.get(order.size() - 1);
    }

    private record Outcome(int runsBat, int extras, ExtraType extraType, boolean wicket) {
    }

    private static Outcome rollOutcome(RandomGenerator random) {
        int roll = random.nextInt(100);
        if (roll < 26) return new Outcome(0, 0, ExtraType.NONE, false);      // dot
        if (roll < 56) return new Outcome(1, 0, ExtraType.NONE, false);      // single
        if (roll < 70) return new Outcome(2, 0, ExtraType.NONE, false);      // two
        if (roll < 72) return new Outcome(3, 0, ExtraType.NONE, false);      // three
        if (roll < 82) return new Outcome(4, 0, ExtraType.NONE, false);      // four
        if (roll < 87) return new Outcome(6, 0, ExtraType.NONE, false);      // six
        if (roll < 92) return new Outcome(0, 0, ExtraType.NONE, true);       // wicket
        if (roll < 95) {
            int wideRuns = random.nextInt(10) == 0 ? 2 : 1;
            return new Outcome(0, wideRuns, ExtraType.WIDE, false);          // wide
        }
        if (roll < 97) {
            int[] batChoices = {0, 1, 2, 4};
            int bat = batChoices[random.nextInt(batChoices.length)];
            return new Outcome(bat, 1, ExtraType.NO_BALL, false);            // no-ball
        }
        if (roll < 99) {
            return new Outcome(0, 1 + random.nextInt(2), ExtraType.LEG_BYE, false); // leg bye
        }
        return new Outcome(0, 1 + random.nextInt(2), ExtraType.BYE, false);  // bye
    }
}
