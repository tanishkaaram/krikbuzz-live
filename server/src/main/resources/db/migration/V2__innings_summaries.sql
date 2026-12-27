-- Stores one grounded 3-highlight summary per completed innings
CREATE TABLE innings_summaries (
    match_id     VARCHAR(64) NOT NULL REFERENCES matches(id),
    cycle        INT         NOT NULL CHECK (cycle >= 1),
    innings      INT         NOT NULL CHECK (innings IN (1, 2)),
    batting_team VARCHAR(80) NOT NULL,
    bowling_team VARCHAR(80) NOT NULL,
    total_runs   INT         NOT NULL CHECK (total_runs >= 0),
    wickets      INT         NOT NULL CHECK (wickets BETWEEN 0 AND 10),
    overs        VARCHAR(12) NOT NULL,
    highlights   JSONB       NOT NULL,
    source       VARCHAR(10) NOT NULL CHECK (source IN ('AI', 'TEMPLATE')),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (match_id, cycle, innings)
);
