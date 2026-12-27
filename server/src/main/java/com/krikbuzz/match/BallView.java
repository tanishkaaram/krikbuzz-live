package com.krikbuzz.match;

import java.time.Instant;

/**
 * JSON view of a single ball delivery shared by REST replay and WebSocket fan-out.
 * Always includes type="ball" and increasing integer seq per the API contract.
 */
public record BallView(
        String type,
        String matchId,
        long seq,
        int cycle,
        int innings,
        int over,
        int ballInOver,
        int runsOffBat,
        int extraRuns,
        int totalRuns,
        String extraType,
        boolean legal,
        boolean wicket,
        String wicketType,
        String batsman,
        String bowler,
        int scoreRuns,
        int scoreWickets,
        int legalBalls,
        String overs,
        double runRate,
        String commentary,
        String commentarySource,
        Instant createdAt
) {
    public static BallView from(Ball b) {
        return new BallView(
                "ball",
                b.getMatchId(),
                b.getSeq(),
                b.getCycle(),
                b.getInnings(),
                b.getOverNumber(),
                b.getLegalBallInOver(),
                b.getRunsOffBat(),
                b.getExtraRuns(),
                b.getTotalRuns(),
                b.getExtraType().name().toLowerCase(),
                b.isLegal(),
                b.isWicket(),
                b.getWicketType(),
                b.getBatsman(),
                b.getBowler(),
                b.getScoreRuns(),
                b.getScoreWickets(),
                b.getInningsLegalBalls(),
                CricketMath.formatOvers(b.getInningsLegalBalls()),
                CricketMath.runRate(b.getScoreRuns(), b.getInningsLegalBalls()),
                b.getCommentary(),
                b.getCommentarySource().name().toLowerCase(),
                b.getCreatedAt()
        );
    }
}
