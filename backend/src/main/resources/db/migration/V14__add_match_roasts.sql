-- One "who threw?" verdict per team per match. A finished match never changes, so the AI is paid
-- for once and everyone who opens the same match afterwards gets the stored result.
CREATE TABLE match_roasts (
    id            BIGSERIAL PRIMARY KEY,
    match_id      VARCHAR(40)  NOT NULL,
    team_id       INTEGER      NOT NULL,
    source        VARCHAR(10)  NOT NULL,
    content       TEXT         NOT NULL,
    input_tokens  INTEGER      NOT NULL DEFAULT 0,
    output_tokens INTEGER      NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_match_roasts UNIQUE (match_id, team_id)
);
