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
@Table(name = "balls")
public class BallEntity {

    @Id
    private UUID id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Column(nullable = false)
    private long seq;

    @Column(nullable = false)
    private int innings;

    @Column(name = "over_num", nullable = false)
    private int overNum;

    @Column(name = "ball_in_over", nullable = false)
    private int ballInOver;

    @Column(nullable = false, length = 100)
    private String batter;

    @Column(nullable = false, length = 100)
    private String bowler;

    @Column(name = "non_striker", nullable = false, length = 100)
    private String nonStriker;

    @Column(name = "runs_bat", nullable = false)
    private int runsBat;

    @Column(nullable = false)
    private int extras;

    @Enumerated(EnumType.STRING)
    @Column(name = "extra_type", nullable = false, length = 16)
    private ExtraType extraType;

    @Column(nullable = false)
    private boolean wicket;

    @Column(name = "wicket_type", length = 32)
    private String wicketType;

    @Column(name = "dismissed_batter", length = 100)
    private String dismissedBatter;

    @Column(name = "is_legal", nullable = false)
    private boolean legal;

    @Column(name = "ball_timestamp", nullable = false)
    private Instant ballTimestamp;

    @Column(columnDefinition = "TEXT")
    private String commentary;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected BallEntity() {
    }

    public BallEntity(
            UUID id,
            String matchId,
            UUID runId,
            long seq,
            int innings,
            int overNum,
            int ballInOver,
            String batter,
            String bowler,
            String nonStriker,
            int runsBat,
            int extras,
            ExtraType extraType,
            boolean wicket,
            String wicketType,
            String dismissedBatter,
            boolean legal,
            Instant ballTimestamp
    ) {
        this.id = id;
        this.matchId = matchId;
        this.runId = runId;
        this.seq = seq;
        this.innings = innings;
        this.overNum = overNum;
        this.ballInOver = ballInOver;
        this.batter = batter;
        this.bowler = bowler;
        this.nonStriker = nonStriker;
        this.runsBat = runsBat;
        this.extras = extras;
        this.extraType = extraType;
        this.wicket = wicket;
        this.wicketType = wicketType;
        this.dismissedBatter = dismissedBatter;
        this.legal = legal;
        this.ballTimestamp = ballTimestamp;
        this.createdAt = ballTimestamp;
    }

    public UUID getId() { return id; }
    public String getMatchId() { return matchId; }
    public UUID getRunId() { return runId; }
    public long getSeq() { return seq; }
    public int getInnings() { return innings; }
    public int getOverNum() { return overNum; }
    public int getBallInOver() { return ballInOver; }
    public String getBatter() { return batter; }
    public String getBowler() { return bowler; }
    public String getNonStriker() { return nonStriker; }
    public int getRunsBat() { return runsBat; }
    public int getExtras() { return extras; }
    public ExtraType getExtraType() { return extraType; }
    public boolean isWicket() { return wicket; }
    public String getWicketType() { return wicketType; }
    public String getDismissedBatter() { return dismissedBatter; }
    public boolean isLegal() { return legal; }
    public Instant getBallTimestamp() { return ballTimestamp; }
    public String getCommentary() { return commentary; }
    public Instant getCreatedAt() { return createdAt; }
}
