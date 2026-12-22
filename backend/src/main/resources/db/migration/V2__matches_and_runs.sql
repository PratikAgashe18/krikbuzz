CREATE TABLE matches (
    id               VARCHAR(64)  PRIMARY KEY,
    title            VARCHAR(200) NOT NULL,
    team_a           VARCHAR(80)  NOT NULL,
    team_b           VARCHAR(80)  NOT NULL,
    status           VARCHAR(24)  NOT NULL CHECK (status IN ('LIVE', 'BETWEEN_INNINGS', 'COMPLETED')),
    overs_limit      INT          NOT NULL CHECK (overs_limit > 0),
    current_run_id   UUID         NOT NULL,
    run_number       BIGINT       NOT NULL DEFAULT 1,
    -- Authoritative monotonic sequence; NEVER reset across loops, restarts, or retention pruning.
    last_seq         BIGINT       NOT NULL DEFAULT 0,
    -- Over state locked with SELECT ... FOR UPDATE for both ball creation and prediction insertion.
    innings          INT          NOT NULL DEFAULT 1 CHECK (innings IN (1, 2)),
    current_over     INT          NOT NULL DEFAULT 0 CHECK (current_over >= 0),
    ball_in_over     INT          NOT NULL DEFAULT 0 CHECK (ball_in_over >= 0),
    target_runs      INT,
    innings1_runs    INT          NOT NULL DEFAULT 0,
    innings1_wickets INT          NOT NULL DEFAULT 0,
    innings1_balls   INT          NOT NULL DEFAULT 0,
    innings2_runs    INT          NOT NULL DEFAULT 0,
    innings2_wickets INT          NOT NULL DEFAULT 0,
    innings2_balls   INT          NOT NULL DEFAULT 0,
    is_demo          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE match_runs (
    run_id     UUID        PRIMARY KEY,
    match_id   VARCHAR(64) NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    run_number BIGINT      NOT NULL,
    is_current BOOLEAN     NOT NULL DEFAULT FALSE,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ended_at   TIMESTAMPTZ,
    UNIQUE (match_id, run_number)
);

CREATE INDEX idx_match_runs_match_run_number ON match_runs (match_id, run_number DESC);
CREATE INDEX idx_match_runs_current ON match_runs (match_id) WHERE is_current = TRUE;

-- Always ensure the live demo match exists from initial migration.
INSERT INTO matches (
    id, title, team_a, team_b, status, overs_limit,
    current_run_id, run_number, last_seq, innings, current_over, ball_in_over, is_demo
)
VALUES (
    'demo',
    'Mumbai Mavericks vs Bengaluru Blazers',
    'Mumbai Mavericks',
    'Bengaluru Blazers',
    'LIVE',
    5,
    '00000000-0000-0000-0000-000000000001',
    1,
    0,
    1,
    0,
    0,
    TRUE
)
ON CONFLICT (id) DO NOTHING;

INSERT INTO match_runs (run_id, match_id, run_number, is_current)
VALUES ('00000000-0000-0000-0000-000000000001', 'demo', 1, TRUE)
ON CONFLICT (run_id) DO NOTHING;
