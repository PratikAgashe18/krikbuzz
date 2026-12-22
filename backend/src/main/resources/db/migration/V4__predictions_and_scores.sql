CREATE TABLE predictions (
    id         UUID        PRIMARY KEY,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    match_id   VARCHAR(64) NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    -- Plain UUID (no cascading FK to match_runs) so pruning old runs never removes user history.
    run_id     UUID        NOT NULL,
    innings    INT         NOT NULL CHECK (innings IN (1, 2)),
    over_num   INT         NOT NULL CHECK (over_num >= 1),
    bucket     VARCHAR(8)  NOT NULL CHECK (bucket IN ('0-5', '6-10', '11+')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, match_id, run_id, innings, over_num)
);

CREATE INDEX idx_predictions_lookup ON predictions (match_id, run_id, innings, over_num);

-- Idempotency marker guaranteeing each over is scored at most once across instances/restarts.
CREATE TABLE scored_overs (
    match_id      VARCHAR(64) NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    run_id        UUID        NOT NULL,
    innings       INT         NOT NULL CHECK (innings IN (1, 2)),
    over_num      INT         NOT NULL CHECK (over_num >= 1),
    actual_runs   INT         NOT NULL CHECK (actual_runs >= 0),
    actual_bucket VARCHAR(8)  NOT NULL CHECK (actual_bucket IN ('0-5', '6-10', '11+')),
    scored_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (match_id, run_id, innings, over_num)
);

-- Permanent per-prediction score records; decoupled from match_runs/balls retention.
CREATE TABLE prediction_scores (
    id               UUID        PRIMARY KEY,
    prediction_id    UUID        NOT NULL UNIQUE REFERENCES predictions (id) ON DELETE CASCADE,
    user_id          UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    match_id         VARCHAR(64) NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    run_id           UUID        NOT NULL,
    innings          INT         NOT NULL CHECK (innings IN (1, 2)),
    over_num         INT         NOT NULL CHECK (over_num >= 1),
    predicted_bucket VARCHAR(8)  NOT NULL CHECK (predicted_bucket IN ('0-5', '6-10', '11+')),
    actual_runs      INT         NOT NULL CHECK (actual_runs >= 0),
    actual_bucket    VARCHAR(8)  NOT NULL CHECK (actual_bucket IN ('0-5', '6-10', '11+')),
    points           INT         NOT NULL CHECK (points IN (0, 3, 10)),
    scored_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_prediction_scores_match_user ON prediction_scores (match_id, user_id);

-- Permanent aggregate leaderboard table preserved across demo run pruning.
CREATE TABLE user_scores (
    match_id           VARCHAR(64) NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    user_id            UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    total_points       INT         NOT NULL DEFAULT 0,
    exact_hits         INT         NOT NULL DEFAULT 0,
    adjacent_hits      INT         NOT NULL DEFAULT 0,
    predictions_scored INT         NOT NULL DEFAULT 0,
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (match_id, user_id)
);

CREATE INDEX idx_user_scores_leaderboard ON user_scores (match_id, total_points DESC, exact_hits DESC);
