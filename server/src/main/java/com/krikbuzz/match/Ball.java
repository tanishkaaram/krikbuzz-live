package com.krikbuzz.match;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * JPA entity representing a single delivery stored with an atomic per-match seq.
 * Captures both the ball outcome and the exact running innings score snapshot.
 */
@Entity
@Table(name = "balls")
public class Ball {

    public enum ExtraType { NONE, WIDE, NO_BALL, BYE, LEG_BYE }
    public enum CommentarySource { PENDING, AI, TEMPLATE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(nullable = false)
    private long seq;

    @Column(nullable = false)
    private int cycle;

    @Column(nullable = false)
    private int innings;

    @Column(name = "over_number", nullable = false)
    private int overNumber;

    @Column(name = "legal_ball_in_over", nullable = false)
    private int legalBallInOver;

    @Column(name = "runs_off_bat", nullable = false)
    private int runsOffBat;

    @Column(name = "extra_runs", nullable = false)
    private int extraRuns;

    @Column(name = "total_runs", nullable = false)
    private int totalRuns;

    @Enumerated(EnumType.STRING)
    @Column(name = "extra_type", nullable = false, length = 10)
    private ExtraType extraType;

    @Column(name = "is_legal", nullable = false)
    private boolean legal;

    @Column(name = "is_wicket", nullable = false)
    private boolean wicket;

    @Column(name = "wicket_type", length = 30)
    private String wicketType;

    @Column(nullable = false, length = 80)
    private String batsman;

    @Column(nullable = false, length = 80)
    private String bowler;

    @Column(name = "score_runs", nullable = false)
    private int scoreRuns;

    @Column(name = "score_wickets", nullable = false)
    private int scoreWickets;

    @Column(name = "innings_legal_balls", nullable = false)
    private int inningsLegalBalls;

    @Column(columnDefinition = "TEXT")
    private String commentary;

    @Enumerated(EnumType.STRING)
    @Column(name = "commentary_source", nullable = false, length = 10)
    private CommentarySource commentarySource = CommentarySource.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Ball() {}

    public Ball(
            String matchId,
            long seq,
            int cycle,
            int innings,
            int overNumber,
            int legalBallInOver,
            int runsOffBat,
            int extraRuns,
            ExtraType extraType,
            boolean legal,
            boolean wicket,
            String wicketType,
            String batsman,
            String bowler,
            int scoreRuns,
            int scoreWickets,
            int inningsLegalBalls
    ) {
        this.matchId = matchId;
        this.seq = seq;
        this.cycle = cycle;
        this.innings = innings;
        this.overNumber = overNumber;
        this.legalBallInOver = legalBallInOver;
        this.runsOffBat = runsOffBat;
        this.extraRuns = extraRuns;
        this.totalRuns = runsOffBat + extraRuns;
        this.extraType = extraType;
        this.legal = legal;
        this.wicket = wicket;
        this.wicketType = wicketType;
        this.batsman = batsman;
        this.bowler = bowler;
        this.scoreRuns = scoreRuns;
        this.scoreWickets = scoreWickets;
        this.inningsLegalBalls = inningsLegalBalls;
    }

    public Long getId() { return id; }
    public String getMatchId() { return matchId; }
    public long getSeq() { return seq; }
    public int getCycle() { return cycle; }
    public int getInnings() { return innings; }
    public int getOverNumber() { return overNumber; }
    public int getLegalBallInOver() { return legalBallInOver; }
    public int getRunsOffBat() { return runsOffBat; }
    public int getExtraRuns() { return extraRuns; }
    public int getTotalRuns() { return totalRuns; }
    public ExtraType getExtraType() { return extraType; }
    public boolean isLegal() { return legal; }
    public boolean isWicket() { return wicket; }
    public String getWicketType() { return wicketType; }
    public String getBatsman() { return batsman; }
    public String getBowler() { return bowler; }
    public int getScoreRuns() { return scoreRuns; }
    public int getScoreWickets() { return scoreWickets; }
    public int getInningsLegalBalls() { return inningsLegalBalls; }
    public String getCommentary() { return commentary; }
    public CommentarySource getCommentarySource() { return commentarySource; }
    public Instant getCreatedAt() { return createdAt; }

    public void setCommentary(String commentary, CommentarySource source) {
        this.commentary = commentary;
        this.commentarySource = source;
    }
}
