package com.krikbuzz.live.unit;

import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.prediction.OpenOverResolver;
import com.krikbuzz.live.prediction.OpenOverResolver.OpenOver;
import com.krikbuzz.live.prediction.PredictionBucket;
import com.krikbuzz.live.simulator.CricketEngine;
import com.krikbuzz.live.simulator.CricketEngine.BallInput;
import com.krikbuzz.live.simulator.CricketEngine.State;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PredictionUnitTest {

    @Test
    void everyPredictedAndActualBucketPairScoresCorrectly() {
        assertThat(PredictionBucket.LOW.scoreAgainst(PredictionBucket.LOW)).isEqualTo(10);
        assertThat(PredictionBucket.LOW.scoreAgainst(PredictionBucket.MEDIUM)).isEqualTo(3);
        assertThat(PredictionBucket.LOW.scoreAgainst(PredictionBucket.HIGH)).isEqualTo(0);

        assertThat(PredictionBucket.MEDIUM.scoreAgainst(PredictionBucket.LOW)).isEqualTo(3);
        assertThat(PredictionBucket.MEDIUM.scoreAgainst(PredictionBucket.MEDIUM)).isEqualTo(10);
        assertThat(PredictionBucket.MEDIUM.scoreAgainst(PredictionBucket.HIGH)).isEqualTo(3);

        assertThat(PredictionBucket.HIGH.scoreAgainst(PredictionBucket.LOW)).isEqualTo(0);
        assertThat(PredictionBucket.HIGH.scoreAgainst(PredictionBucket.MEDIUM)).isEqualTo(3);
        assertThat(PredictionBucket.HIGH.scoreAgainst(PredictionBucket.HIGH)).isEqualTo(10);
    }

    @Test
    void mapsRunsIncludingBoundariesToExactBucketAndRejectsInvalidLabels() {
        assertThat(PredictionBucket.forRuns(0)).isEqualTo(PredictionBucket.LOW);
        assertThat(PredictionBucket.forRuns(5)).isEqualTo(PredictionBucket.LOW);
        assertThat(PredictionBucket.forRuns(6)).isEqualTo(PredictionBucket.MEDIUM);
        assertThat(PredictionBucket.forRuns(10)).isEqualTo(PredictionBucket.MEDIUM);
        assertThat(PredictionBucket.forRuns(11)).isEqualTo(PredictionBucket.HIGH);
        assertThat(PredictionBucket.forRuns(25)).isEqualTo(PredictionBucket.HIGH);

        assertThatThrownBy(() -> PredictionBucket.fromLabel("5-10"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PredictionBucket.forRuns(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void openOverResolverCoversWideStartLastOverAllOutAndMatchEndBoundaries() {
        // Before innings 1 starts -> (1, 1)
        State s = CricketEngine.initialState(2);
        assertThat(OpenOverResolver.resolve(s)).contains(new OpenOver(1, 1));

        // First ball is a wide -> over 1 HAS started -> (1, 2) is open!
        s = CricketEngine.applyBall(s, new BallInput(1, 1, 1, "A1", "B1", "A2", 0, 1, ExtraType.WIDE, false, null, false));
        assertThat(OpenOverResolver.resolve(s)).contains(new OpenOver(1, 2));

        // Complete over 1 (6 legal balls) -> over 2 not started yet -> (1, 2) stays open
        for (int i = 2; i <= 7; i++) {
            s = CricketEngine.applyBall(s, new BallInput(1, 1, i, "A1", "B1", "A2", 1, 0, ExtraType.NONE, false, null, true));
        }
        assertThat(OpenOverResolver.resolve(s)).contains(new OpenOver(1, 2));

        // Start last over of innings 1 (over 2 of 2) -> (2, 1) becomes open!
        s = CricketEngine.applyBall(s, new BallInput(1, 2, 1, "A1", "B2", "A2", 0, 0, ExtraType.NONE, false, null, true));
        assertThat(OpenOverResolver.resolve(s)).contains(new OpenOver(2, 1));

        // Complete innings 1 -> before innings 2 starts, (2, 1) is open
        for (int i = 2; i <= 6; i++) {
            s = CricketEngine.applyBall(s, new BallInput(1, 2, i, "A1", "B2", "A2", 0, 0, ExtraType.NONE, false, null, true));
        }
        assertThat(s.inningsEnded()).isTrue();
        assertThat(OpenOverResolver.resolve(s)).contains(new OpenOver(2, 1));

        // Start innings 2 over 1 -> (2, 2)
        s = CricketEngine.startInnings2(s);
        s = CricketEngine.applyBall(s, new BallInput(2, 1, 1, "B1", "A1", "B2", 0, 0, ExtraType.NONE, false, null, true));
        assertThat(OpenOverResolver.resolve(s)).contains(new OpenOver(2, 2));

        // Finish over 1, start final over 2 of innings 2 -> NO over open (empty!)
        for (int i = 2; i <= 6; i++) {
            s = CricketEngine.applyBall(s, new BallInput(2, 1, i, "B1", "A1", "B2", 0, 0, ExtraType.NONE, false, null, true));
        }
        s = CricketEngine.applyBall(s, new BallInput(2, 2, 1, "B1", "A2", "B2", 0, 0, ExtraType.NONE, false, null, true));
        assertThat(OpenOverResolver.resolve(s)).isEqualTo(Optional.empty());
    }
}
