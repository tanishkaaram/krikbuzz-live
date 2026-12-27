package com.krikbuzz.match;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure cricket arithmetic helpers for legal balls, overs display, and run rate.
 * Ensures wides and no-balls never advance the legal ball count or over number.
 */
public final class CricketMath {

    private CricketMath() {}

    public static boolean isLegalDelivery(Ball.ExtraType extraType) {
        return extraType != Ball.ExtraType.WIDE && extraType != Ball.ExtraType.NO_BALL;
    }

    public static String formatOvers(int legalBalls) {
        int completedOvers = Math.max(0, legalBalls) / 6;
        int balls = Math.max(0, legalBalls) % 6;
        return completedOvers + "." + balls;
    }

    public static double runRate(int runs, int legalBalls) {
        if (legalBalls <= 0) {
            return 0.0;
        }
        double rr = (runs * 6.0) / legalBalls;
        return BigDecimal.valueOf(rr).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    public static String bucketForRuns(int overRuns) {
        if (overRuns <= 5) {
            return "0-5";
        }
        if (overRuns <= 10) {
            return "6-10";
        }
        return "11+";
    }
}
