package com.krikbuzz.ai;

import com.krikbuzz.config.AppProps;
import com.krikbuzz.match.Ball;
import com.krikbuzz.match.BallRecordedEvent;
import com.krikbuzz.match.BallRepository;
import com.krikbuzz.match.BallView;
import com.krikbuzz.ws.MatchHub;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generates one-line ball commentary asynchronously with LRU caching and rate limiting.
 * Validates every number in AI output against the ball data and falls back to templates on mismatch.
 */
@Service
public class CommentaryService {

    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d+");

    private final GeminiClient gemini;
    private final BallRepository balls;
    private final MatchHub hub;
    private final long minIntervalMs;
    private final Map<String, String> cache;
    private final AtomicLong lastAiCallMs = new AtomicLong(0);

    public CommentaryService(GeminiClient gemini, BallRepository balls, MatchHub hub, AppProps props) {
        this.gemini = gemini;
        this.balls = balls;
        this.hub = hub;
        this.minIntervalMs = Math.max(0L, props.ai().commentaryMinIntervalMs());
        int maxCache = Math.max(16, props.ai().commentaryCacheSize());
        this.cache = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > maxCache;
            }
        });
    }

    @Async("aiExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBallRecorded(BallRecordedEvent event) {
        BallView ball = event.ball();
        Result result = generateFor(ball);

        balls.findByMatchIdAndSeq(ball.matchId(), ball.seq()).ifPresent(entity -> {
            entity.setCommentary(result.text(), result.source());
            balls.save(entity);
        });

        hub.broadcastEvent(ball.matchId(), Map.of(
                "type", "commentary",
                "matchId", ball.matchId(),
                "seq", ball.seq(),
                "text", result.text(),
                "source", result.source().name().toLowerCase()
        ));
    }

    public record Result(String text, Ball.CommentarySource source) {}

    public Result generateFor(BallView ball) {
        String key = cacheKey(ball);
        String cached = cache.get(key);
        if (cached != null) {
            return new Result(cached, Ball.CommentarySource.AI);
        }

        if (gemini.isConfigured() && acquireRateLimitSlot()) {
            String prompt = """
                    Write EXACTLY one punchy cricket commentary sentence (max 18 words) using ONLY the facts below.
                    Do NOT invent any other statistics, milestones, player history, or numbers.
                    Bowler: %s | Batsman: %s | Over: %s | Extra: %s | Runs off bat: %d | Extra runs: %d | Total runs: %d | Wicket: %s (%s) | Score: %d/%d
                    """.formatted(
                    ball.bowler(), ball.batsman(), ball.overs(), ball.extraType(),
                    ball.runsOffBat(), ball.extraRuns(), ball.totalRuns(),
                    ball.wicket(), ball.wicketType() == null ? "none" : ball.wicketType(),
                    ball.scoreRuns(), ball.scoreWickets()
            );
            Optional<String> aiText = gemini.generateText(prompt, 50);
            if (aiText.isPresent()) {
                String cleaned = aiText.get().replaceAll("\\s+", " ").trim();
                if (!cleaned.isEmpty() && numbersAreGrounded(cleaned, ball)) {
                    cache.put(key, cleaned);
                    return new Result(cleaned, Ball.CommentarySource.AI);
                }
            }
        }
        return new Result(templateFor(ball), Ball.CommentarySource.TEMPLATE);
    }

    public boolean numbersAreGrounded(String text, BallView ball) {
        Set<Integer> allowed = new HashSet<>();
        allowed.add(ball.innings());
        allowed.add(ball.over());
        allowed.add(ball.ballInOver());
        allowed.add(ball.runsOffBat());
        allowed.add(ball.extraRuns());
        allowed.add(ball.totalRuns());
        allowed.add(ball.scoreRuns());
        allowed.add(ball.scoreWickets());
        allowed.add(ball.legalBalls());
        allowed.add(ball.legalBalls() / 6);
        allowed.add(ball.legalBalls() % 6);
        Matcher matcher = NUMBER_PATTERN.matcher(text);
        while (matcher.find()) {
            int found = Integer.parseInt(matcher.group());
            if (!allowed.contains(found)) {
                return false;
            }
        }
        return true;
    }

    public String templateFor(BallView ball) {
        if (ball.wicket()) {
            String kind = ball.wicketType() == null ? "out" : ball.wicketType();
            return "WICKET! " + ball.bowler() + " removes " + ball.batsman() + " (" + kind + ") — score "
                    + ball.scoreRuns() + "/" + ball.scoreWickets() + ".";
        }
        if ("wide".equals(ball.extraType())) {
            return "Wide from " + ball.bowler() + ", +" + ball.extraRuns() + " extra. Score "
                    + ball.scoreRuns() + "/" + ball.scoreWickets() + ".";
        }
        if ("no_ball".equals(ball.extraType())) {
            return "No-ball by " + ball.bowler() + "! " + ball.totalRuns() + " added, free hit energy stays high.";
        }
        if (ball.runsOffBat() == 6) {
            return "SIX! " + ball.batsman() + " launches " + ball.bowler() + " into the stands!";
        }
        if (ball.runsOffBat() == 4) {
            return "FOUR! Crisp strike from " + ball.batsman() + " off " + ball.bowler() + ".";
        }
        if (ball.runsOffBat() == 0) {
            return "Dot ball — tidy delivery from " + ball.bowler() + " to " + ball.batsman() + ".";
        }
        return ball.batsman() + " takes " + ball.runsOffBat() + " off " + ball.bowler()
                + ", moving the score to " + ball.scoreRuns() + "/" + ball.scoreWickets() + ".";
    }

    private boolean acquireRateLimitSlot() {
        long now = System.currentTimeMillis();
        long prev = lastAiCallMs.get();
        if (now - prev < minIntervalMs) {
            return false;
        }
        return lastAiCallMs.compareAndSet(prev, now);
    }

    private String cacheKey(BallView ball) {
        return ball.batsman() + "|" + ball.bowler() + "|" + ball.extraType() + "|"
                + ball.runsOffBat() + "|" + ball.extraRuns() + "|" + ball.wicket() + "|" + ball.wicketType();
    }
}
