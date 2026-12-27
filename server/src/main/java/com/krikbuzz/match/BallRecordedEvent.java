package com.krikbuzz.match;

/**
 * Spring domain event published after a ball is committed to PostgreSQL.
 * Decouples WebSocket fan-out, over scoring, and async AI commentary from the core write.
 */
public record BallRecordedEvent(
        BallView ball,
        boolean overCompleted,
        boolean inningsEnded,
        boolean cycleEnded,
        String battingTeam,
        String bowlingTeam
) {}
