-- Users (signup always assigns role = 'FAN')
CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    name          VARCHAR(100) NOT NULL,
    role          VARCHAR(10)  NOT NULL DEFAULT 'FAN' CHECK (role IN ('FAN', 'ADMIN')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Matches (demo match row has id = 'demo' and loops forever by incrementing cycle)
CREATE TABLE matches (
    id                VARCHAR(64)  PRIMARY KEY,
    name              VARCHAR(150) NOT NULL,
    team_a            VARCHAR(80)  NOT NULL,
    team_b            VARCHAR(80)  NOT NULL,
    overs_per_innings INT          NOT NULL DEFAULT 5 CHECK (overs_per_innings > 0),
    status            VARCHAR(20)  NOT NULL DEFAULT 'LIVE' CHECK (status IN ('LIVE', 'PAUSED', 'COMPLETED')),
    cycle             INT          NOT NULL DEFAULT 1 CHECK (cycle >= 1),
    last_seq          BIGINT       NOT NULL DEFAULT 0 CHECK (last_seq >= 0),
    current_innings   INT          NOT NULL DEFAULT 1 CHECK (current_innings IN (1, 2)),
    target_runs       INT,
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Every delivery (atomic per-match seq keeps increasing across cycles and restarts)
CREATE TABLE balls (
    id                  BIGSERIAL   PRIMARY KEY,
    match_id            VARCHAR(64) NOT NULL REFERENCES matches(id),
    seq                 BIGINT      NOT NULL CHECK (seq > 0),
    cycle               INT         NOT NULL CHECK (cycle >= 1),
    innings             INT         NOT NULL CHECK (innings IN (1, 2)),
    over_number         INT         NOT NULL CHECK (over_number >= 1),
    legal_ball_in_over  INT         NOT NULL CHECK (legal_ball_in_over BETWEEN 0 AND 6),
    runs_off_bat        INT         NOT NULL DEFAULT 0 CHECK (runs_off_bat >= 0),
    extra_runs          INT         NOT NULL DEFAULT 0 CHECK (extra_runs >= 0),
    total_runs          INT         NOT NULL CHECK (total_runs = runs_off_bat + extra_runs),
    extra_type          VARCHAR(10) NOT NULL DEFAULT 'NONE'
                        CHECK (extra_type IN ('NONE', 'WIDE', 'NO_BALL', 'BYE', 'LEG_BYE')),
    is_legal            BOOLEAN     NOT NULL,
    is_wicket           BOOLEAN     NOT NULL DEFAULT FALSE,
    wicket_type         VARCHAR(30),
    batsman             VARCHAR(80) NOT NULL,
    bowler              VARCHAR(80) NOT NULL,
    score_runs          INT         NOT NULL CHECK (score_runs >= 0),
    score_wickets       INT         NOT NULL CHECK (score_wickets BETWEEN 0 AND 10),
    innings_legal_balls INT         NOT NULL CHECK (innings_legal_balls >= 0),
    commentary          TEXT,
    commentary_source   VARCHAR(10) NOT NULL DEFAULT 'PENDING'
                        CHECK (commentary_source IN ('PENDING', 'AI', 'TEMPLATE')),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (match_id, seq),
    CHECK (extra_type NOT IN ('WIDE', 'NO_BALL') OR is_legal = FALSE)
);

CREATE INDEX idx_balls_match_cycle_innings_over
    ON balls (match_id, cycle, innings, over_number);

-- One prediction per user, match, cycle, innings and over
CREATE TABLE predictions (
    id             BIGSERIAL   PRIMARY KEY,
    user_id        BIGINT      NOT NULL REFERENCES users(id),
    match_id       VARCHAR(64) NOT NULL REFERENCES matches(id),
    cycle          INT         NOT NULL CHECK (cycle >= 1),
    innings        INT         NOT NULL CHECK (innings IN (1, 2)),
    over_number    INT         NOT NULL CHECK (over_number >= 1),
    bucket         VARCHAR(10) NOT NULL CHECK (bucket IN ('0-5', '6-10', '11+')),
    points_awarded INT         CHECK (points_awarded IN (0, 3, 10)),
    scored_at      TIMESTAMPTZ,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, match_id, cycle, innings, over_number)
);

CREATE INDEX idx_predictions_lookup
    ON predictions (match_id, cycle, innings, over_number);

CREATE INDEX idx_predictions_leaderboard
    ON predictions (match_id, user_id) WHERE points_awarded IS NOT NULL;

-- Ensures each over is scored exactly once (even when zero predictions exist)
CREATE TABLE scored_overs (
    match_id      VARCHAR(64) NOT NULL REFERENCES matches(id),
    cycle         INT         NOT NULL CHECK (cycle >= 1),
    innings       INT         NOT NULL CHECK (innings IN (1, 2)),
    over_number   INT         NOT NULL CHECK (over_number >= 1),
    total_runs    INT         NOT NULL CHECK (total_runs >= 0),
    actual_bucket VARCHAR(10) NOT NULL CHECK (actual_bucket IN ('0-5', '6-10', '11+')),
    scored_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (match_id, cycle, innings, over_number)
);

-- Fan chat messages (rejected abusive messages return 422 and are not stored)
CREATE TABLE chat_messages (
    id         BIGSERIAL   PRIMARY KEY,
    match_id   VARCHAR(64) NOT NULL REFERENCES matches(id),
    user_id    BIGINT      NOT NULL REFERENCES users(id),
    text       TEXT        NOT NULL CHECK (char_length(text) BETWEEN 1 AND 500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_chat_match_created ON chat_messages (match_id, created_at DESC);

-- Seed the always-live demo match row
INSERT INTO matches (id, name, team_a, team_b, overs_per_innings, status, cycle, last_seq, current_innings)
VALUES ('demo', 'India vs Australia — Live Demo', 'IND', 'AUS', 5, 'LIVE', 1, 0, 1);
