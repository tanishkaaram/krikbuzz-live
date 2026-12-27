package com.krikbuzz.prediction;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * JPA entity representing a fan's run-bucket prediction for one over.
 * Enforces uniqueness per user, match, cycle, innings, and over via DB constraint.
 */
@Entity
@Table(name = "predictions")
public class Prediction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(nullable = false)
    private int cycle;

    @Column(nullable = false)
    private int innings;

    @Column(name = "over_number", nullable = false)
    private int overNumber;

    @Column(nullable = false, length = 10)
    private String bucket;

    @Column(name = "points_awarded")
    private Integer pointsAwarded;

    @Column(name = "scored_at")
    private Instant scoredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Prediction() {}

    public Prediction(Long userId, String matchId, int cycle, int innings, int overNumber, String bucket) {
        this.userId = userId;
        this.matchId = matchId;
        this.cycle = cycle;
        this.innings = innings;
        this.overNumber = overNumber;
        this.bucket = bucket;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getMatchId() { return matchId; }
    public int getCycle() { return cycle; }
    public int getInnings() { return innings; }
    public int getOverNumber() { return overNumber; }
    public String getBucket() { return bucket; }
    public Integer getPointsAwarded() { return pointsAwarded; }
    public Instant getScoredAt() { return scoredAt; }
    public Instant getCreatedAt() { return createdAt; }
}
