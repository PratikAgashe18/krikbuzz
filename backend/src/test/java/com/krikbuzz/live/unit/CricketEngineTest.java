package com.krikbuzz.live.unit;

import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.simulator.CricketEngine;
import com.krikbuzz.live.simulator.CricketEngine.BallInput;
import com.krikbuzz.live.simulator.CricketEngine.State;
import com.krikbuzz.live.simulator.CricketEngine.StepResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class CricketEngineTest {

    @Test
    void overCountsOnlyLegalBallsWhileBallInOverIncrementsForEveryDelivery() {
        State s = CricketEngine.initialState(2);
        String opener1 = s.striker();
        String opener2 = s.nonStriker();

        // Ball 1: legal dot
        s = CricketEngine.applyBall(s, new BallInput(1, 1, 1, opener1, "B1", opener2, 0, 0, ExtraType.NONE, false, null, true));
        assertThat(s.currentOver()).isEqualTo(1);
        assertThat(s.ballInOver()).isEqualTo(1);
        assertThat(s.legalBallsInOver()).isEqualTo(1);

        // Ball 2: wide (not legal; ballInOver becomes 2, legalBallsInOver stays 1)
        s = CricketEngine.applyBall(s, new BallInput(1, 1, 2, opener1, "B1", opener2, 0, 1, ExtraType.WIDE, false, null, false));
        assertThat(s.currentOver()).isEqualTo(1);
        assertThat(s.ballInOver()).isEqualTo(2);
        assertThat(s.legalBallsInOver()).isEqualTo(1);
        assertThat(s.striker()).isEqualTo(opener1); // 1 wide does not swap strike

        // Ball 3: no-ball with 1 bat run (not legal; rotates strike!)
        s = CricketEngine.applyBall(s, new BallInput(1, 1, 3, opener1, "B1", opener2, 1, 1, ExtraType.NO_BALL, false, null, false));
        assertThat(s.currentOver()).isEqualTo(1);
        assertThat(s.ballInOver()).isEqualTo(3);
        assertThat(s.legalBallsInOver()).isEqualTo(1);
        assertThat(s.striker()).isEqualTo(opener2);

        // Ball 4: legal leg-bye for 1 (swaps strike back to opener1)
        s = CricketEngine.applyBall(s, new BallInput(1, 1, 4, opener2, "B1", opener1, 0, 1, ExtraType.LEG_BYE, false, null, true));
        assertThat(s.legalBallsInOver()).isEqualTo(2);
        assertThat(s.striker()).isEqualTo(opener1);

        // Balls 5, 6, 7: 3 legal dots
        for (int i = 5; i <= 7; i++) {
            s = CricketEngine.applyBall(s, new BallInput(1, 1, i, opener1, "B1", opener2, 0, 0, ExtraType.NONE, false, null, true));
        }
        assertThat(s.currentOver()).isEqualTo(1);
        assertThat(s.legalBallsInOver()).isEqualTo(5);

        // Ball 8: 6th legal ball (bye for 2 -> even, no run swap, then end-of-over swap!)
        s = CricketEngine.applyBall(s, new BallInput(1, 1, 8, opener1, "B1", opener2, 0, 2, ExtraType.BYE, false, null, true));
        assertThat(s.currentOver()).isEqualTo(2);
        assertThat(s.ballInOver()).isEqualTo(0);
        assertThat(s.legalBallsInOver()).isEqualTo(0);
        assertThat(s.innings1Balls()).isEqualTo(6);
        assertThat(s.innings1Runs()).isEqualTo(6); // 1w + (1+1)nb + 1lb + 2b
        assertThat(s.lastOverBowler()).isEqualTo("B1");
        assertThat(s.striker()).isEqualTo(opener2);
    }

    @Test
    void wicketBringsNextBatterAndEndOfOverSwapsIncomingBatter() {
        State s = CricketEngine.initialState(2);
        String opener1 = s.striker();
        String opener2 = s.nonStriker();

        // 5 legal dots first
        for (int i = 1; i <= 5; i++) {
            s = CricketEngine.applyBall(s, new BallInput(1, 1, i, opener1, "B1", opener2, 0, 0, ExtraType.NONE, false, null, true));
        }
        // Wicket on 6th legal ball -> Batter #3 enters, then over swap puts Batter #3 at non-striker end!
        s = CricketEngine.applyBall(s, new BallInput(1, 1, 6, opener1, "B1", opener2, 0, 0, ExtraType.NONE, true, opener1, true));
        assertThat(s.innings1Wickets()).isEqualTo(1);
        assertThat(s.currentOver()).isEqualTo(2);
        assertThat(s.striker()).isEqualTo(opener2);
        assertThat(s.nonStriker()).isEqualTo(CricketEngine.TEAM_A_BATTERS.get(2));
    }

    @Test
    void endsInningsOnTenWickets() {
        State s = CricketEngine.initialState(20);
        for (int w = 1; w <= 10; w++) {
            s = CricketEngine.applyBall(s, new BallInput(
                    1, 1 + (w - 1) / 6, ((w - 1) % 6) + 1,
                    s.striker(), "B1", s.nonStriker(), 0, 0, ExtraType.NONE, true, s.striker(), true
            ));
        }
        assertThat(s.innings1Wickets()).isEqualTo(10);
        assertThat(s.inningsEnded()).isTrue();
        assertThat(s.matchEnded()).isFalse();
    }

    @Test
    void endsInningsAtOverLimitAndSecondInningsEndsWhenTargetPassed() {
        State s = CricketEngine.initialState(1);
        for (int i = 1; i <= 6; i++) {
            s = CricketEngine.applyBall(s, new BallInput(
                    1, 1, i, s.striker(), "B1", s.nonStriker(), 1, 0, ExtraType.NONE, false, null, true
            ));
        }
        assertThat(s.innings1Runs()).isEqualTo(6);
        assertThat(s.inningsEnded()).isTrue();
        assertThat(s.matchEnded()).isFalse();

        // Start innings 2 -> target is 7
        s = CricketEngine.startInnings2(s);
        assertThat(s.targetRuns()).isEqualTo(7);

        // 4 + 4 = 8 >= 7 -> match ends immediately after 2 balls
        s = CricketEngine.applyBall(s, new BallInput(2, 1, 1, s.striker(), "A1", s.nonStriker(), 4, 0, ExtraType.NONE, false, null, true));
        assertThat(s.matchEnded()).isFalse();
        s = CricketEngine.applyBall(s, new BallInput(2, 1, 2, s.striker(), "A1", s.nonStriker(), 4, 0, ExtraType.NONE, false, null, true));
        assertThat(s.innings2Runs()).isEqualTo(8);
        assertThat(s.inningsEnded()).isTrue();
        assertThat(s.matchEnded()).isTrue();
    }

    @Test
    void fullSimulatedMatchNeverRepeatsConsecutiveBowlerAndReconstructsIdentically() {
        Random rng = new Random(42L);
        State live = CricketEngine.initialState(5);
        List<BallInput> history = new ArrayList<>();
        String prevOverBowler = null;
        int prevInnings = 1;
        int prevOver = 1;

        while (!live.matchEnded()) {
            StepResult step = CricketEngine.nextDelivery(live, rng);
            var b = step.ball();
            if (b.innings() != prevInnings) {
                prevOverBowler = null;
                prevInnings = b.innings();
                prevOver = b.over();
            } else if (b.over() != prevOver) {
                assertThat(b.bowler()).isNotEqualTo(prevOverBowler);
                prevOver = b.over();
            }
            prevOverBowler = b.bowler();

            history.add(new BallInput(
                    b.innings(), b.over(), b.ballInOver(),
                    b.batter(), b.bowler(), b.nonStriker(),
                    b.runsBat(), b.extras(), b.extraType(),
                    b.wicket(), b.dismissedBatter(), b.isLegal()
            ));
            live = step.nextState();

            State reconstructed = CricketEngine.reconstructState(5, history);
            assertThat(reconstructed.innings()).isEqualTo(live.innings());
            assertThat(reconstructed.innings1Runs()).isEqualTo(live.innings1Runs());
            assertThat(reconstructed.innings2Runs()).isEqualTo(live.innings2Runs());
            assertThat(reconstructed.currentOver()).isEqualTo(live.currentOver());
            assertThat(reconstructed.ballInOver()).isEqualTo(live.ballInOver());
            assertThat(reconstructed.legalBallsInOver()).isEqualTo(live.legalBallsInOver());
            assertThat(reconstructed.striker()).isEqualTo(live.striker());
            assertThat(reconstructed.lastOverBowler()).isEqualTo(live.lastOverBowler());
            assertThat(reconstructed.inningsEnded()).isEqualTo(live.inningsEnded());
            assertThat(reconstructed.matchEnded()).isEqualTo(live.matchEnded());
            assertThat(reconstructed.bowlerOversCompleted()).isEqualTo(live.bowlerOversCompleted());
        }
    }

    @Test
    void bowlerLimitIsOneFifthOfInningsOversAndNeverConsecutiveAcrossFiveHundredT20Matches() {
        assertThat(CricketEngine.maxOversPerBowler(20)).isEqualTo(4);
        assertThat(CricketEngine.maxOversPerBowler(15)).isEqualTo(3);
        assertThat(CricketEngine.maxOversPerBowler(10)).isEqualTo(2);
        assertThat(CricketEngine.maxOversPerBowler(5)).isEqualTo(1);

        verifyBowlerLimits(20, 4, 500);
        verifyBowlerLimits(5, 1, 100);
    }

    private void verifyBowlerLimits(int oversLimit, int maxPerBowler, int matches) {
        for (int seed = 1; seed <= matches; seed++) {
            Random rng = new Random(seed * 31L + oversLimit);
            State state = CricketEngine.initialState(oversLimit);
            Map<String, Integer> inn1Overs = new HashMap<>();
            Map<String, Integer> inn2Overs = new HashMap<>();
            String prevBowler = null;
            int prevInnings = 1;
            int prevOver = 0;

            while (!state.matchEnded()) {
                StepResult step = CricketEngine.nextDelivery(state, rng);
                var b = step.ball();
                if (b.innings() != prevInnings) {
                    prevBowler = null;
                    prevOver = 0;
                    prevInnings = b.innings();
                }
                if (b.over() != prevOver) {
                    assertThat(b.bowler())
                            .as("seed=%d inn=%d over=%d consecutive bowler", seed, b.innings(), b.over())
                            .isNotEqualTo(prevBowler);
                    Map<String, Integer> tracker = b.innings() == 1 ? inn1Overs : inn2Overs;
                    int count = tracker.merge(b.bowler(), 1, Integer::sum);
                    assertThat(count)
                            .as("seed=%d inn=%d bowler=%s exceeded max %d overs",
                                    seed, b.innings(), b.bowler(), maxPerBowler)
                            .isLessThanOrEqualTo(maxPerBowler);
                    prevOver = b.over();
                    prevBowler = b.bowler();
                }
                state = step.nextState();
            }
        }
    }
}
