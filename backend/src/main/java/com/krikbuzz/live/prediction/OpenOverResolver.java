package com.krikbuzz.live.prediction;

import com.krikbuzz.live.simulator.CricketEngine.State;

import java.util.Optional;

/**
 * Determines the single currently open over for predictions from reconstructed match state.
 * Overs are numbered from 1. Before an innings starts, its over 1 is open.
 * An over locks the instant its first delivery (including a wide or no-ball) is bowled.
 */
public final class OpenOverResolver {

    public record OpenOver(int innings, int over) {
    }

    private OpenOverResolver() {
    }

    public static Optional<OpenOver> resolve(State state) {
        if (state.matchEnded()) {
            return Optional.empty();
        }
        if (state.innings() == 1 && state.inningsEnded()) {
            return Optional.of(new OpenOver(2, 1));
        }
        boolean currentOverNotStarted = state.ballInOver() == 0 && state.legalBallsInOver() == 0;
        if (currentOverNotStarted) {
            return Optional.of(new OpenOver(state.innings(), state.currentOver()));
        }
        if (state.currentOver() < state.oversLimit()) {
            return Optional.of(new OpenOver(state.innings(), state.currentOver() + 1));
        }
        // Final over of innings is already in progress.
        if (state.innings() == 1) {
            return Optional.of(new OpenOver(2, 1));
        }
        return Optional.empty();
    }
}
