package com.krikbuzz.live.match;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "matches")
public class MatchEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "team_a", nullable = false, length = 80)
    private String teamA;

    @Column(name = "team_b", nullable = false, length = 80)
    private String teamB;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private MatchStatus status;

    @Column(name = "overs_limit", nullable = false)
    private int oversLimit;

    @Column(name = "current_run_id", nullable = false)
    private UUID currentRunId;

    @Column(name = "run_number", nullable = false)
    private long runNumber;

    @Column(name = "last_seq", nullable = false)
    private long lastSeq;

    @Column(nullable = false)
    private int innings;

    @Column(name = "current_over", nullable = false)
    private int currentOver;

    @Column(name = "ball_in_over", nullable = false)
    private int ballInOver;

    @Column(name = "target_runs")
    private Integer targetRuns;

    @Column(name = "innings1_runs", nullable = false)
    private int innings1Runs;

    @Column(name = "innings1_wickets", nullable = false)
    private int innings1Wickets;

    @Column(name = "innings1_balls", nullable = false)
    private int innings1Balls;

    @Column(name = "innings2_runs", nullable = false)
    private int innings2Runs;

    @Column(name = "innings2_wickets", nullable = false)
    private int innings2Wickets;

    @Column(name = "innings2_balls", nullable = false)
    private int innings2Balls;

    @Column(name = "is_demo", nullable = false)
    private boolean demo;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MatchEntity() {
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public String getTeamA() { return teamA; }
    public String getTeamB() { return teamB; }
    public MatchStatus getStatus() { return status; }
    public int getOversLimit() { return oversLimit; }
    public UUID getCurrentRunId() { return currentRunId; }
    public long getRunNumber() { return runNumber; }
    public long getLastSeq() { return lastSeq; }
    public int getInnings() { return innings; }
    public int getCurrentOver() { return currentOver; }
    public int getBallInOver() { return ballInOver; }
    public Integer getTargetRuns() { return targetRuns; }
    public int getInnings1Runs() { return innings1Runs; }
    public int getInnings1Wickets() { return innings1Wickets; }
    public int getInnings1Balls() { return innings1Balls; }
    public int getInnings2Runs() { return innings2Runs; }
    public int getInnings2Wickets() { return innings2Wickets; }
    public int getInnings2Balls() { return innings2Balls; }
    public boolean isDemo() { return demo; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setStatus(MatchStatus status) { this.status = status; }
    public void setOversLimit(int oversLimit) { this.oversLimit = oversLimit; }
    public void setCurrentRunId(UUID currentRunId) { this.currentRunId = currentRunId; }
    public void setRunNumber(long runNumber) { this.runNumber = runNumber; }
    public void setLastSeq(long lastSeq) { this.lastSeq = lastSeq; }
    public void setInnings(int innings) { this.innings = innings; }
    public void setCurrentOver(int currentOver) { this.currentOver = currentOver; }
    public void setBallInOver(int ballInOver) { this.ballInOver = ballInOver; }
    public void setTargetRuns(Integer targetRuns) { this.targetRuns = targetRuns; }
    public void setInnings1Runs(int innings1Runs) { this.innings1Runs = innings1Runs; }
    public void setInnings1Wickets(int innings1Wickets) { this.innings1Wickets = innings1Wickets; }
    public void setInnings1Balls(int innings1Balls) { this.innings1Balls = innings1Balls; }
    public void setInnings2Runs(int innings2Runs) { this.innings2Runs = innings2Runs; }
    public void setInnings2Wickets(int innings2Wickets) { this.innings2Wickets = innings2Wickets; }
    public void setInnings2Balls(int innings2Balls) { this.innings2Balls = innings2Balls; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
