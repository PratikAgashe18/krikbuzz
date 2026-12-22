CREATE TABLE balls (
    id               UUID         PRIMARY KEY,
    match_id         VARCHAR(64)  NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    -- Deleting pruned match_runs cascades to old balls without touching matches.last_seq or user scores.
    run_id           UUID         NOT NULL REFERENCES match_runs (run_id) ON DELETE CASCADE,
    seq              BIGINT       NOT NULL,
    innings          INT          NOT NULL CHECK (innings IN (1, 2)),
    over_num         INT          NOT NULL CHECK (over_num >= 1),
    ball_in_over     INT          NOT NULL CHECK (ball_in_over >= 1),
    batter           VARCHAR(100) NOT NULL,
    bowler           VARCHAR(100) NOT NULL,
    non_striker      VARCHAR(100) NOT NULL,
    runs_bat         INT          NOT NULL CHECK (runs_bat >= 0),
    extras           INT          NOT NULL CHECK (extras >= 0),
    extra_type       VARCHAR(16)  NOT NULL DEFAULT 'NONE'
                     CHECK (extra_type IN ('NONE', 'WIDE', 'NO_BALL', 'BYE', 'LEG_BYE')),
    wicket           BOOLEAN      NOT NULL DEFAULT FALSE,
    wicket_type      VARCHAR(32),
    dismissed_batter VARCHAR(100),
    is_legal         BOOLEAN      NOT NULL,
    ball_timestamp   TIMESTAMPTZ  NOT NULL,
    commentary       TEXT,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (match_id, seq)
);

CREATE INDEX idx_balls_match_seq ON balls (match_id, seq);
CREATE INDEX idx_balls_match_run_seq ON balls (match_id, run_id, seq);
CREATE INDEX idx_balls_run_innings_over ON balls (run_id, innings, over_num);
