package com.krikbuzz.match;

import com.krikbuzz.common.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Core match service that atomically records deliveries and serves scoreboard/replay queries.
 * Handles wides, no-balls, innings transitions, and endless cycle rollover while keeping seq monotonic.
 */
@Service
public class MatchService {

    public record DeliveryInput(
            int runsOffBat,
            int extraRuns,
            Ball.ExtraType extraType,
            boolean wicket,
            String wicketType,
            String batsman,
            String bowler
    ) {}

    private final MatchRepository matches;
    private final BallRepository balls;
    private final ApplicationEventPublisher events;

    public MatchService(MatchRepository matches, BallRepository balls, ApplicationEventPublisher events) {
        this.matches = matches;
        this.balls = balls;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<MatchView> listMatches() {
        return matches.findAll().stream().map(this::toView).toList();
    }

    @Transactional(readOnly = true)
    public MatchView getMatch(String matchId) {
        Match match = matches.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));
        return toView(match);
    }

    @Transactional(readOnly = true)
    public Map<String, List<BallView>> getBallsSince(String matchId, long sinceSeq) {
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        List<BallView> list = balls.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, Math.max(0L, sinceSeq))
                .stream()
                .map(BallView::from)
                .toList();
        return Map.of("balls", list);
    }

    @Transactional
    public BallView recordDelivery(String matchId, DeliveryInput input) {
        Match match = matches.findByIdForUpdate(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));

        Ball.ExtraType extraType = input.extraType() == null ? Ball.ExtraType.NONE : input.extraType();
        int runsOffBat = Math.max(0, input.runsOffBat());
        int extraRuns = Math.max(0, input.extraRuns());
        boolean legal = CricketMath.isLegalDelivery(extraType);

        int cycle = match.getCycle();
        int innings = match.getCurrentInnings();
        String battingTeam = innings == 1 ? match.getTeamA() : match.getTeamB();
        String bowlingTeam = innings == 1 ? match.getTeamB() : match.getTeamA();

        Optional<Ball> prevOpt = balls.findTopByMatchIdAndCycleAndInningsOrderBySeqDesc(matchId, cycle, innings);
        int prevRuns = prevOpt.map(Ball::getScoreRuns).orElse(0);
        int prevWickets = prevOpt.map(Ball::getScoreWickets).orElse(0);
        int prevLegalBalls = prevOpt.map(Ball::getInningsLegalBalls).orElse(0);

        // Over number is 1-based; extras on the first ball of an over belong to that over.
        int overNumber = (prevLegalBalls / 6) + 1;
        int newLegalBalls = legal ? prevLegalBalls + 1 : prevLegalBalls;
        int ballInOver = legal ? ((prevLegalBalls % 6) + 1) : (prevLegalBalls % 6);

        int newRuns = prevRuns + runsOffBat + extraRuns;
        int newWickets = (input.wicket() && prevWickets < 10) ? prevWickets + 1 : prevWickets;
        boolean wicketRecorded = newWickets > prevWickets;
        String wicketType = wicketRecorded
                ? (input.wicketType() == null || input.wicketType().isBlank() ? "caught" : input.wicketType())
                : null;

        long seq = matches.incrementAndGetSeq(matchId);

        Ball ball = new Ball(
                matchId,
                seq,
                cycle,
                innings,
                overNumber,
                ballInOver,
                runsOffBat,
                extraRuns,
                extraType,
                legal,
                wicketRecorded,
                wicketType,
                input.batsman(),
                input.bowler(),
                newRuns,
                newWickets,
                newLegalBalls
        );
        ball = balls.save(ball);

        boolean overFinishedByBalls = legal && (newLegalBalls % 6 == 0);
        int maxLegalBalls = match.getOversPerInnings() * 6;
        boolean inningsEnded = newLegalBalls >= maxLegalBalls
                || newWickets >= 10
                || (innings == 2 && match.getTargetRuns() != null && newRuns >= match.getTargetRuns());
        boolean overCompleted = overFinishedByBalls || inningsEnded;
        boolean cycleEnded = false;

        match.setLastSeq(seq);
        match.setUpdatedAt(Instant.now());
        if (inningsEnded) {
            if (innings == 1) {
                match.setCurrentInnings(2);
                match.setTargetRuns(newRuns + 1);
            } else {
                match.setCycle(cycle + 1);
                match.setCurrentInnings(1);
                match.setTargetRuns(null);
                cycleEnded = true;
            }
        }
        matches.save(match);

        BallView view = BallView.from(ball);
        events.publishEvent(new BallRecordedEvent(view, overCompleted, inningsEnded, cycleEnded, battingTeam, bowlingTeam));
        return view;
    }

    private MatchView toView(Match match) {
        Optional<Ball> latest = balls.findTopByMatchIdAndCycleAndInningsOrderBySeqDesc(
                match.getId(), match.getCycle(), match.getCurrentInnings());
        int runs = latest.map(Ball::getScoreRuns).orElse(0);
        int wickets = latest.map(Ball::getScoreWickets).orElse(0);
        int legalBalls = latest.map(Ball::getInningsLegalBalls).orElse(0);
        String battingTeam = match.getCurrentInnings() == 1 ? match.getTeamA() : match.getTeamB();
        String bowlingTeam = match.getCurrentInnings() == 1 ? match.getTeamB() : match.getTeamA();
        return new MatchView(
                match.getId(),
                match.getName(),
                match.getTeamA(),
                match.getTeamB(),
                battingTeam,
                bowlingTeam,
                match.getStatus(),
                match.getCycle(),
                match.getCurrentInnings(),
                match.getOversPerInnings(),
                runs,
                wickets,
                legalBalls,
                CricketMath.formatOvers(legalBalls),
                CricketMath.runRate(runs, legalBalls),
                match.getTargetRuns(),
                match.getLastSeq()
        );
    }
}
