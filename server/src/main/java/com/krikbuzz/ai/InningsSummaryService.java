package com.krikbuzz.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.Ball;
import com.krikbuzz.match.BallRecordedEvent;
import com.krikbuzz.match.BallRepository;
import com.krikbuzz.match.CricketMath;
import com.krikbuzz.ws.MatchHub;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generates and stores a grounded 3-highlight summary whenever an innings ends.
 * Runs asynchronously after commit and falls back to database-written highlights if AI fails or drifts.
 */
@Service
public class InningsSummaryService {

    private static final Logger log = LoggerFactory.getLogger(InningsSummaryService.class);
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d+");

    public record SummaryView(
            String type,
            String matchId,
            int cycle,
            int innings,
            String battingTeam,
            String bowlingTeam,
            int totalRuns,
            int wickets,
            String overs,
            List<String> highlights,
            String source,
            Instant createdAt
    ) {}

    private final BallRepository balls;
    private final GeminiClient gemini;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final MatchHub hub;

    public InningsSummaryService(
            BallRepository balls,
            GeminiClient gemini,
            JdbcTemplate jdbc,
            ObjectMapper objectMapper,
            MatchHub hub
    ) {
        this.balls = balls;
        this.gemini = gemini;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.hub = hub;
    }

    @Async("aiExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBallRecorded(BallRecordedEvent event) {
        if (!event.inningsEnded()) {
            return;
        }
        try {
            generateAndSave(
                    event.ball().matchId(),
                    event.ball().cycle(),
                    event.ball().innings(),
                    event.battingTeam(),
                    event.bowlingTeam()
            );
        } catch (Exception e) {
            log.warn("Innings summary generation failed: {}", e.getMessage());
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<SummaryView> generateAndSave(
            String matchId, int cycle, int innings, String battingTeam, String bowlingTeam
    ) {
        List<Ball> inningsBalls = balls.findByMatchIdAndCycleOrderBySeqAsc(matchId, cycle).stream()
                .filter(b -> b.getInnings() == innings)
                .toList();
        if (inningsBalls.isEmpty()) {
            return Optional.empty();
        }

        Ball last = inningsBalls.get(inningsBalls.size() - 1);
        int totalRuns = last.getScoreRuns();
        int wickets = last.getScoreWickets();
        int legalBalls = last.getInningsLegalBalls();
        String overs = CricketMath.formatOvers(legalBalls);
        double rr = CricketMath.runRate(totalRuns, legalBalls);

        Map<String, Integer> batterRuns = new HashMap<>();
        Map<String, Integer> bowlerWickets = new HashMap<>();
        Map<String, Integer> bowlerRuns = new HashMap<>();
        int fours = 0;
        int sixes = 0;
        int extras = 0;

        for (Ball b : inningsBalls) {
            batterRuns.merge(b.getBatsman(), b.getRunsOffBat(), Integer::sum);
            bowlerRuns.merge(b.getBowler(), b.getTotalRuns(), Integer::sum);
            if (b.isWicket()) {
                bowlerWickets.merge(b.getBowler(), 1, Integer::sum);
            }
            if (b.getRunsOffBat() == 4) fours++;
            if (b.getRunsOffBat() == 6) sixes++;
            extras += b.getExtraRuns();
        }

        var topBatter = batterRuns.entrySet().stream()
                .max(Map.Entry.<String, Integer>comparingByValue()
                        .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .orElseThrow();

        var bestBowlerName = bowlerRuns.keySet().stream()
                .max(Comparator.<String>comparingInt(k -> bowlerWickets.getOrDefault(k, 0))
                        .thenComparingInt(k -> -bowlerRuns.getOrDefault(k, 0)))
                .orElseThrow();
        int bestBowlerWkts = bowlerWickets.getOrDefault(bestBowlerName, 0);
        int bestBowlerConceded = bowlerRuns.getOrDefault(bestBowlerName, 0);

        List<String> fallback = List.of(
                battingTeam + " finished on " + totalRuns + "/" + wickets + " in " + overs + " overs (RR " + String.format("%.2f", rr) + ").",
                "Top scorer: " + topBatter.getKey() + " with " + topBatter.getValue() + " runs (" + fours + " four(s), " + sixes + " six(es) in the innings).",
                "Pick of the bowlers: " + bestBowlerName + " took " + bestBowlerWkts + " wicket(s) for " + bestBowlerConceded + " runs (" + extras + " extra(s) conceded)."
        );

        Set<Integer> allowedNums = new HashSet<>(Arrays.asList(
                totalRuns, wickets, legalBalls / 6, legalBalls % 6,
                topBatter.getValue(), fours, sixes, extras, bestBowlerWkts, bestBowlerConceded,
                innings, (int) Math.floor(rr), (int) Math.round((rr % 1) * 100)
        ));

        List<String> highlights = fallback;
        String source = "TEMPLATE";
        if (gemini.isConfigured()) {
            Optional<List<String>> aiLines = tryAiHighlights(
                    battingTeam, bowlingTeam, totalRuns, wickets, overs,
                    topBatter.getKey(), topBatter.getValue(),
                    bestBowlerName, bestBowlerWkts, bestBowlerConceded,
                    fours, sixes, extras, allowedNums
            );
            if (aiLines.isPresent()) {
                highlights = aiLines.get();
                source = "AI";
            }
        }

        String jsonHighlights = toJson(highlights);
        int inserted = jdbc.update("""
                INSERT INTO innings_summaries
                    (match_id, cycle, innings, batting_team, bowling_team, total_runs, wickets, overs, highlights, source)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                ON CONFLICT DO NOTHING
                """,
                matchId, cycle, innings, battingTeam, bowlingTeam,
                totalRuns, wickets, overs, jsonHighlights, source
        );
        if (inserted == 0) {
            return Optional.empty();
        }

        SummaryView view = new SummaryView(
                "innings_summary", matchId, cycle, innings, battingTeam, bowlingTeam,
                totalRuns, wickets, overs, highlights, source.toLowerCase(), Instant.now()
        );
        hub.broadcastEvent(matchId, view);
        return Optional.of(view);
    }

    @Transactional(readOnly = true)
    public List<SummaryView> recentSummaries(String matchId) {
        return jdbc.query("""
                SELECT match_id, cycle, innings, batting_team, bowling_team,
                       total_runs, wickets, overs, highlights::text AS highlights_json, source, created_at
                FROM innings_summaries
                WHERE match_id = ?
                ORDER BY cycle DESC, innings DESC
                LIMIT 6
                """,
                (rs, rowNum) -> new SummaryView(
                        "innings_summary",
                        rs.getString("match_id"),
                        rs.getInt("cycle"),
                        rs.getInt("innings"),
                        rs.getString("batting_team"),
                        rs.getString("bowling_team"),
                        rs.getInt("total_runs"),
                        rs.getInt("wickets"),
                        rs.getString("overs"),
                        fromJsonList(rs.getString("highlights_json")),
                        rs.getString("source").toLowerCase(),
                        rs.getTimestamp("created_at").toInstant()
                ),
                matchId
        );
    }

    private Optional<List<String>> tryAiHighlights(
            String battingTeam, String bowlingTeam, int totalRuns, int wickets, String overs,
            String topBatter, int topRuns, String bestBowler, int bestWkts, int bestConceded,
            int fours, int sixes, int extras, Set<Integer> allowedNums
    ) {
        String prompt = """
                Write EXACTLY 3 crisp one-sentence cricket innings highlights (one per line, no bullets or numbering).
                Use ONLY the exact numbers below and do NOT invent any other numbers or facts.
                Batting: %s | Bowling: %s | Total: %d/%d in %s overs
                Top scorer: %s (%d runs) | Boundaries: %d fours, %d sixes | Extras: %d
                Best bowler: %s (%d wickets for %d runs)
                """.formatted(
                battingTeam, bowlingTeam, totalRuns, wickets, overs,
                topBatter, topRuns, fours, sixes, extras,
                bestBowler, bestWkts, bestConceded
        );
        Optional<String> raw = gemini.generateText(prompt, 140);
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        List<String> lines = Arrays.stream(raw.get().split("\\R"))
                .map(s -> s.replaceFirst("^[-*•\\d.]+\\s*", "").trim())
                .filter(s -> !s.isEmpty())
                .limit(3)
                .toList();
        if (lines.size() != 3) {
            return Optional.empty();
        }
        for (String line : lines) {
            Matcher m = NUMBER_PATTERN.matcher(line);
            while (m.find()) {
                if (!allowedNums.contains(Integer.parseInt(m.group()))) {
                    return Optional.empty();
                }
            }
        }
        return Optional.of(lines);
    }

    private String toJson(List<String> list) {
        try {
            return objectMapper.writeValueAsString(list);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize highlights", e);
        }
    }

    private List<String> fromJsonList(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
