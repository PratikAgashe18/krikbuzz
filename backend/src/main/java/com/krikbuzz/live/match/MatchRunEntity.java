package com.krikbuzz.live.match;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "match_runs")
public class MatchRunEntity {

    @Id
    @Column(name = "run_id")
    private UUID runId;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(name = "run_number", nullable = false)
    private long runNumber;

    @Column(name = "is_current", nullable = false)
    private boolean current;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    protected MatchRunEntity() {
    }

    public MatchRunEntity(UUID runId, String matchId, long runNumber, boolean current, Instant startedAt) {
        this.runId = runId;
        this.matchId = matchId;
        this.runNumber = runNumber;
        this.current = current;
        this.startedAt = startedAt;
    }

    public UUID getRunId() { return runId; }
    public String getMatchId() { return matchId; }
    public long getRunNumber() { return runNumber; }
    public boolean isCurrent() { return current; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getEndedAt() { return endedAt; }

    public void markEnded(Instant endedAt) {
        this.current = false;
        this.endedAt = endedAt;
    }
}
