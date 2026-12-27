package com.krikbuzz.match;

/**
 * JSON summary of a match including its live scoreboard state.
 * Returned by GET /api/matches with exact legal overs and run rate.
 */
public record MatchView(
        String id,
        String name,
        String teamA,
        String teamB,
        String battingTeam,
        String bowlingTeam,
        String status,
        int cycle,
        int currentInnings,
        int oversPerInnings,
        int runs,
        int wickets,
        int legalBalls,
        String overs,
        double runRate,
        Integer targetRuns,
        long lastSeq
) {}
