CREATE TABLE innings_summaries (
    id              UUID        PRIMARY KEY,
    match_id        VARCHAR(64) NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    run_id          UUID        NOT NULL REFERENCES match_runs (run_id) ON DELETE CASCADE,
    innings         INT         NOT NULL CHECK (innings IN (1, 2)),
    runs            INT         NOT NULL CHECK (runs >= 0),
    wickets         INT         NOT NULL CHECK (wickets >= 0),
    overs_display   VARCHAR(16) NOT NULL,
    highlights_json TEXT        NOT NULL,
    source          VARCHAR(16) NOT NULL CHECK (source IN ('LLM', 'TEMPLATE')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (match_id, run_id, innings)
);
