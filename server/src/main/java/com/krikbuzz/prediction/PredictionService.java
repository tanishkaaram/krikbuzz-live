package com.krikbuzz.prediction;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.BallRecordedEvent;
import com.krikbuzz.match.BallRepository;
import com.krikbuzz.match.CricketMath;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.ws.MatchHub;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages prediction submission, over locking, once-per-over scoring, and leaderboard aggregation.
 * Awards 10 points for an exact bucket, 3 for an adjacent bucket, and 0 otherwise.
 */
@Service
public class PredictionService {

    public static final Set<String> VALID_BUCKETS = Set.of("0-5", "6-10", "11+");
    private static final List<String> BUCKET_ORDER = List.of("0-5", "6-10", "11+");

    public record PredictionView(
            Long id,
            String matchId,
            int cycle,
            int innings,
            int over,
            String bucket,
            Integer pointsAwarded
    ) {
        public static PredictionView from(Prediction p) {
            return new PredictionView(p.getId(), p.getMatchId(), p.getCycle(), p.getInnings(),
                    p.getOverNumber(), p.getBucket(), p.getPointsAwarded());
        }
    }

    public record LeaderboardEntry(
            int rank,
            Long userId,
            String name,
            int points,
            int predictionsScored
    ) {}

    private final PredictionRepository predictions;
    private final MatchRepository matches;
    private final BallRepository balls;
    private final JdbcTemplate jdbc;
    private final MatchHub hub;

    public PredictionService(
            PredictionRepository predictions,
            MatchRepository matches,
            BallRepository balls,
            JdbcTemplate jdbc,
            MatchHub hub
    ) {
        this.predictions = predictions;
        this.matches = matches;
        this.balls = balls;
        this.jdbc = jdbc;
        this.hub = hub;
    }

    @Transactional
    public PredictionView submit(Long userId, String matchId, int innings, int over, String bucket) {
        String normalizedBucket = bucket == null ? "" : bucket.trim();
        if (!VALID_BUCKETS.contains(normalizedBucket)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Bucket must be one of: 0-5, 6-10, 11+");
        }

        Match match = matches.findByIdForUpdate(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));

        if (innings != match.getCurrentInnings()) {
            throw new ApiException(HttpStatus.CONFLICT, "Predictions are only open for the current innings (" + match.getCurrentInnings() + ")");
        }
        if (over < 1 || over > match.getOversPerInnings()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Over must be between 1 and " + match.getOversPerInnings());
        }

        int cycle = match.getCycle();
        boolean started = balls.existsByMatchIdAndCycleAndInningsAndOverNumberGreaterThanEqual(
                matchId, cycle, innings, over);
        if (started) {
            throw new ApiException(HttpStatus.CONFLICT, "Over " + over + " has already started and predictions are locked");
        }

        if (predictions.existsByUserIdAndMatchIdAndCycleAndInningsAndOverNumber(
                userId, matchId, cycle, innings, over)) {
            throw new ApiException(HttpStatus.CONFLICT, "You have already predicted for innings " + innings + " over " + over);
        }

        Prediction saved = predictions.save(new Prediction(userId, matchId, cycle, innings, over, normalizedBucket));
        return PredictionView.from(saved);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onBallRecorded(BallRecordedEvent event) {
        if (!event.overCompleted()) {
            return;
        }
        scoreOverOnce(
                event.ball().matchId(),
                event.ball().cycle(),
                event.ball().innings(),
                event.ball().over()
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean scoreOverOnce(String matchId, int cycle, int innings, int overNumber) {
        int totalRuns = balls.sumRunsInOver(matchId, cycle, innings, overNumber);
        String actualBucket = CricketMath.bucketForRuns(totalRuns);

        int inserted = jdbc.update(
                "INSERT INTO scored_overs (match_id, cycle, innings, over_number, total_runs, actual_bucket) " +
                        "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                matchId, cycle, innings, overNumber, totalRuns, actualBucket
        );
        if (inserted == 0) {
            return false; // Already scored
        }

        int exactPts = 10;
        int adjPts = 3;
        jdbc.update("""
                UPDATE predictions
                SET points_awarded = CASE
                        WHEN bucket = ? THEN ?
                        WHEN (bucket = '0-5' AND ? = '6-10')
                          OR (bucket = '6-10' AND ? IN ('0-5', '11+'))
                          OR (bucket = '11+' AND ? = '6-10') THEN ?
                        ELSE 0
                    END,
                    scored_at = NOW()
                WHERE match_id = ? AND cycle = ? AND innings = ? AND over_number = ? AND points_awarded IS NULL
                """,
                actualBucket, exactPts,
                actualBucket, actualBucket, actualBucket, adjPts,
                matchId, cycle, innings, overNumber
        );

        hub.broadcastEvent(matchId, Map.of(
                "type", "leaderboard_updated",
                "matchId", matchId,
                "cycle", cycle,
                "innings", innings,
                "over", overNumber,
                "totalRuns", totalRuns,
                "actualBucket", actualBucket
        ));
        return true;
    }

    public static int calculatePoints(String predicted, String actual) {
        int p = BUCKET_ORDER.indexOf(predicted);
        int a = BUCKET_ORDER.indexOf(actual);
        if (p < 0 || a < 0) return 0;
        int diff = Math.abs(p - a);
        if (diff == 0) return 10;
        if (diff == 1) return 3;
        return 0;
    }

    @Transactional(readOnly = true)
    public List<LeaderboardEntry> getLeaderboard(String matchId) {
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        AtomicInteger rank = new AtomicInteger(1);
        return jdbc.query("""
                SELECT u.id AS user_id,
                       u.name AS name,
                       COALESCE(SUM(p.points_awarded), 0) AS points,
                       COUNT(p.id) AS scored_count
                FROM predictions p
                JOIN users u ON u.id = p.user_id
                WHERE p.match_id = ? AND p.points_awarded IS NOT NULL
                GROUP BY u.id, u.name
                ORDER BY points DESC, scored_count DESC, u.name ASC
                LIMIT 50
                """,
                (rs, rowNum) -> new LeaderboardEntry(
                        rank.getAndIncrement(),
                        rs.getLong("user_id"),
                        rs.getString("name"),
                        rs.getInt("points"),
                        rs.getInt("scored_count")
                ),
                matchId
        );
    }

    @Transactional(readOnly = true)
    public List<PredictionView> getUserPredictions(Long userId, String matchId) {
        return predictions.findByUserIdAndMatchIdOrderByCreatedAtDesc(userId, matchId)
                .stream()
                .limit(20)
                .map(PredictionView::from)
                .toList();
    }
}
