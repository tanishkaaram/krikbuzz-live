package com.krikbuzz.simulator;

import com.krikbuzz.config.AppProps;
import com.krikbuzz.match.Ball;
import com.krikbuzz.match.BallView;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.match.MatchView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Generates realistic cricket deliveries for the always-live demo match every 2.5s.
 * Reads live state from PostgreSQL on each tick so it resumes seamlessly after restarts.
 */
@Component
public class BallSimulator {

    private static final Logger log = LoggerFactory.getLogger(BallSimulator.class);

    private final MatchService matchService;
    private final AppProps props;

    public BallSimulator(MatchService matchService, AppProps props) {
        this.matchService = matchService;
        this.props = props;
    }

    @Scheduled(fixedRateString = "${app.simulator.interval-ms:2500}", initialDelay = 1500)
    public void scheduledTick() {
        if (!props.simulator().enabled()) {
            return;
        }
        try {
            bowlNext(DemoData.DEMO_MATCH_ID);
        } catch (Exception e) {
            log.warn("Simulator tick failed: {}", e.getMessage());
        }
    }

    public BallView bowlNext(String matchId) {
        MatchView state = matchService.getMatch(matchId);
        int overNumber = (state.legalBalls() / 6) + 1;
        String batsman = DemoData.batterFor(state.currentInnings(), state.wickets());
        String bowler = DemoData.bowlerFor(state.currentInnings(), overNumber);
        return matchService.recordDelivery(matchId, randomDelivery(batsman, bowler));
    }

    public BallView bowlCustom(
            String matchId,
            int runsOffBat,
            int extraRuns,
            Ball.ExtraType extraType,
            boolean wicket,
            String wicketType,
            String batsman,
            String bowler
    ) {
        MatchView state = matchService.getMatch(matchId);
        int overNumber = (state.legalBalls() / 6) + 1;
        String actualBatsman = (batsman == null || batsman.isBlank())
                ? DemoData.batterFor(state.currentInnings(), state.wickets())
                : batsman.trim();
        String actualBowler = (bowler == null || bowler.isBlank())
                ? DemoData.bowlerFor(state.currentInnings(), overNumber)
                : bowler.trim();
        return matchService.recordDelivery(
                matchId,
                new MatchService.DeliveryInput(runsOffBat, extraRuns, extraType, wicket, wicketType, actualBatsman, actualBowler)
        );
    }

    private MatchService.DeliveryInput randomDelivery(String batsman, String bowler) {
        int roll = ThreadLocalRandom.current().nextInt(100);
        if (roll < 7) {
            return new MatchService.DeliveryInput(0, 1, Ball.ExtraType.WIDE, false, null, batsman, bowler);
        }
        if (roll < 11) {
            int batRuns = ThreadLocalRandom.current().nextBoolean() ? 0 : 1;
            return new MatchService.DeliveryInput(batRuns, 1, Ball.ExtraType.NO_BALL, false, null, batsman, bowler);
        }
        if (roll < 19) {
            String kind = DemoData.WICKET_TYPES.get(ThreadLocalRandom.current().nextInt(DemoData.WICKET_TYPES.size()));
            return new MatchService.DeliveryInput(0, 0, Ball.ExtraType.NONE, true, kind, batsman, bowler);
        }
        if (roll < 40) {
            return new MatchService.DeliveryInput(0, 0, Ball.ExtraType.NONE, false, null, batsman, bowler);
        }
        if (roll < 68) {
            return new MatchService.DeliveryInput(1, 0, Ball.ExtraType.NONE, false, null, batsman, bowler);
        }
        if (roll < 80) {
            return new MatchService.DeliveryInput(2, 0, Ball.ExtraType.NONE, false, null, batsman, bowler);
        }
        if (roll < 92) {
            return new MatchService.DeliveryInput(4, 0, Ball.ExtraType.NONE, false, null, batsman, bowler);
        }
        return new MatchService.DeliveryInput(6, 0, Ball.ExtraType.NONE, false, null, batsman, bowler);
    }
}
