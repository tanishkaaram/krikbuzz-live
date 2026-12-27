package com.krikbuzz.match;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CricketMathTest {

    @Test
    void formatsOversFromLegalBallsOnly() {
        assertThat(CricketMath.formatOvers(0)).isEqualTo("0.0");
        assertThat(CricketMath.formatOvers(1)).isEqualTo("0.1");
        assertThat(CricketMath.formatOvers(5)).isEqualTo("0.5");
        assertThat(CricketMath.formatOvers(6)).isEqualTo("1.0");
        assertThat(CricketMath.formatOvers(14)).isEqualTo("2.2");
    }

    @Test
    void computesRunRateCorrectly() {
        assertThat(CricketMath.runRate(0, 0)).isEqualTo(0.0);
        assertThat(CricketMath.runRate(10, 0)).isEqualTo(0.0);
        assertThat(CricketMath.runRate(6, 6)).isEqualTo(6.0);
        assertThat(CricketMath.runRate(10, 3)).isEqualTo(20.0);
        assertThat(CricketMath.runRate(13, 8)).isEqualTo(9.75);
    }

    @Test
    void identifiesWidesAndNoBallsAsIllegal() {
        assertThat(CricketMath.isLegalDelivery(Ball.ExtraType.NONE)).isTrue();
        assertThat(CricketMath.isLegalDelivery(Ball.ExtraType.BYE)).isTrue();
        assertThat(CricketMath.isLegalDelivery(Ball.ExtraType.LEG_BYE)).isTrue();
        assertThat(CricketMath.isLegalDelivery(Ball.ExtraType.WIDE)).isFalse();
        assertThat(CricketMath.isLegalDelivery(Ball.ExtraType.NO_BALL)).isFalse();
    }

    @Test
    void mapsRunsToBuckets() {
        assertThat(CricketMath.bucketForRuns(0)).isEqualTo("0-5");
        assertThat(CricketMath.bucketForRuns(5)).isEqualTo("0-5");
        assertThat(CricketMath.bucketForRuns(6)).isEqualTo("6-10");
        assertThat(CricketMath.bucketForRuns(10)).isEqualTo("6-10");
        assertThat(CricketMath.bucketForRuns(11)).isEqualTo("11+");
        assertThat(CricketMath.bucketForRuns(24)).isEqualTo("11+");
    }
}
