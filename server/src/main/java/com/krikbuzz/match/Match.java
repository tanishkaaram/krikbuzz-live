package com.krikbuzz.match;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * JPA entity representing a cricket match row and its persistent live state.
 * Stores monotonic last_seq and cycle so the demo match loops and resumes cleanly across restarts.
 */
@Entity
@Table(name = "matches")
public class Match {

    @Id
    @Column(length = 64)
    private String id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "team_a", nullable = false, length = 80)
    private String teamA;

    @Column(name = "team_b", nullable = false, length = 80)
    private String teamB;

    @Column(name = "overs_per_innings", nullable = false)
    private int oversPerInnings;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false)
    private int cycle;

    @Column(name = "last_seq", nullable = false)
    private long lastSeq;

    @Column(name = "current_innings", nullable = false)
    private int currentInnings;

    @Column(name = "target_runs")
    private Integer targetRuns;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Match() {}

    public String getId() { return id; }
    public String getName() { return name; }
    public String getTeamA() { return teamA; }
    public String getTeamB() { return teamB; }
    public int getOversPerInnings() { return oversPerInnings; }
    public String getStatus() { return status; }
    public int getCycle() { return cycle; }
    public long getLastSeq() { return lastSeq; }
    public int getCurrentInnings() { return currentInnings; }
    public Integer getTargetRuns() { return targetRuns; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setCycle(int cycle) { this.cycle = cycle; }
    public void setLastSeq(long lastSeq) { this.lastSeq = lastSeq; }
    public void setCurrentInnings(int currentInnings) { this.currentInnings = currentInnings; }
    public void setTargetRuns(Integer targetRuns) { this.targetRuns = targetRuns; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
