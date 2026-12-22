package com.krikbuzz.live.unit;

import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.match.MatchDtos.ScorecardDto;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.ScorecardCalculator;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ScorecardCalculatorTest {

    @Test
    void computesTotalsExtrasBatterAndBowlerStatsCorrectly() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = (MatchEntity) ReflectionTestUtils.invokeGetterMethod(
                new Object() {
                    MatchEntity getMatch() {
                        try {
                            var ctor = MatchEntity.class.getDeclaredConstructor();
                            ctor.setAccessible(true);
                            MatchEntity m = ctor.newInstance();
                            ReflectionTestUtils.setField(m, "id", "demo");
                            ReflectionTestUtils.setField(m, "title", "Test Match");
                            ReflectionTestUtils.setField(m, "teamA", "Team A");
                            ReflectionTestUtils.setField(m, "teamB", "Team B");
                            ReflectionTestUtils.setField(m, "status", com.krikbuzz.live.match.MatchStatus.LIVE);
                            ReflectionTestUtils.setField(m, "oversLimit", 5);
                            ReflectionTestUtils.setField(m, "currentRunId", runId);
                            ReflectionTestUtils.setField(m, "runNumber", 1L);
                            ReflectionTestUtils.setField(m, "lastSeq", 50L);
                            return m;
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    }
                }, "match");

        Instant now = Instant.now();
        List<BallEntity> balls = List.of(
                // seq 46: Batter1 hits 4 off legal ball
                new BallEntity(UUID.randomUUID(), "demo", runId, 46, 1, 1, 1,
                        "Batter1", "Bowler1", "Batter2", 4, 0, ExtraType.NONE, false, null, null, true, now),
                // seq 47: Wide (not legal, not ball faced, bowler concedes 1)
                new BallEntity(UUID.randomUUID(), "demo", runId, 47, 1, 1, 2,
                        "Batter1", "Bowler1", "Batter2", 0, 1, ExtraType.WIDE, false, null, null, false, now),
                // seq 48: No-ball with 6 off bat (not legal, IS ball faced, bowler concedes 7)
                new BallEntity(UUID.randomUUID(), "demo", runId, 48, 1, 1, 3,
                        "Batter1", "Bowler1", "Batter2", 6, 1, ExtraType.NO_BALL, false, null, null, false, now),
                // seq 49: Bye for 2 (legal, ball faced, NOT batter runs, NOT bowler runs conceded)
                new BallEntity(UUID.randomUUID(), "demo", runId, 49, 1, 1, 4,
                        "Batter1", "Bowler1", "Batter2", 0, 2, ExtraType.BYE, false, null, null, true, now),
                // seq 50: Wicket leg-free legal dot ball
                new BallEntity(UUID.randomUUID(), "demo", runId, 50, 1, 1, 5,
                        "Batter1", "Bowler1", "Batter2", 0, 0, ExtraType.NONE, true, "BOWLED", "Batter1", true, now)
        );

        ScorecardDto sc = ScorecardCalculator.calculate(match, balls);

        assertThat(sc.lastSeq()).isEqualTo(50L);
        assertThat(sc.runs()).isEqualTo(14);       // 4 + 1 + 7 + 2 + 0
        assertThat(sc.wickets()).isEqualTo(1);
        assertThat(sc.legalBalls()).isEqualTo(3);
        assertThat(sc.overs()).isEqualTo("0.3");
        assertThat(sc.runRate()).isEqualTo(28.0);  // 14 / 0.5 overs
        assertThat(sc.extras().total()).isEqualTo(4);
        assertThat(sc.extras().wides()).isEqualTo(1);
        assertThat(sc.extras().noBalls()).isEqualTo(1);
        assertThat(sc.extras().byes()).isEqualTo(2);

        var b1 = sc.batters().stream().filter(b -> b.name().equals("Batter1")).findFirst().orElseThrow();
        assertThat(b1.runs()).isEqualTo(10);       // 4 + 6 (bye excluded)
        assertThat(b1.ballsFaced()).isEqualTo(4);  // wide excluded; no-ball, bye, legal included
        assertThat(b1.fours()).isEqualTo(1);
        assertThat(b1.sixes()).isEqualTo(1);
        assertThat(b1.out()).isTrue();

        var bw1 = sc.bowlers().stream().filter(b -> b.name().equals("Bowler1")).findFirst().orElseThrow();
        assertThat(bw1.legalBalls()).isEqualTo(3);
        assertThat(bw1.overs()).isEqualTo("0.3");
        assertThat(bw1.runsConceded()).isEqualTo(12); // 4 + 1w + 7nb (2b excluded)
        assertThat(bw1.wickets()).isEqualTo(1);
    }
}
