CREATE TABLE chat_messages (
    id         UUID         PRIMARY KEY,
    match_id   VARCHAR(64)  NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    user_id    UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    user_name  VARCHAR(120) NOT NULL,
    text       VARCHAR(500) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_chat_messages_match_created ON chat_messages (match_id, created_at DESC);
