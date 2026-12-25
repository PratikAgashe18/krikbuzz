package com.krikbuzz.live.unit;

import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.match.MatchDtos.FullBatterDto;
import com.krikbuzz.live.match.MatchDtos.FullInningsDto;
import com.krikbuzz.live.match.MatchDtos.FullScorecardDto;
import com.krikbuzz.live.match.MatchDtos.ScorecardDto;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.MatchStatus;
import com.krikbuzz.live.match.ScorecardCalculator;
import com.krikbuzz.live.simulator.CricketEngine;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ScorecardCalculatorTest {

    private static MatchEntity createMatch(UUID runId, boolean demo, int oversLimit) {
        try {
            var ctor = MatchEntity.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            MatchEntity m = ctor.newInstance();
            ReflectionTestUtils.setField(m, "id", demo ? "demo" : "custom-1");
            ReflectionTestUtils.setField(m, "title", "Test Match");
            ReflectionTestUtils.setField(m, "teamA", "Team A");
            ReflectionTestUtils.setField(m, "teamB", "Team B");
            ReflectionTestUtils.setField(m, "status", MatchStatus.LIVE);
            ReflectionTestUtils.setField(m, "oversLimit", oversLimit);
            ReflectionTestUtils.setField(m, "currentRunId", runId);
            ReflectionTestUtils.setField(m, "runNumber", 1L);
            ReflectionTestUtils.setField(m, "lastSeq", 50L);
            ReflectionTestUtils.setField(m, "demo", demo);
            return m;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void assertInningsAccountingInvariant(FullInningsDto inn) {
        int batterRunsSum = inn.batters().stream().mapToInt(FullBatterDto::runs).sum();
        assertThat(batterRunsSum + inn.extras().total())
                .as("Innings %d batter runs (%d) + extras (%d) must equal total (%d)",
                        inn.innings(), batterRunsSum, inn.extras().total(), inn.runs())
                .isEqualTo(inn.runs());
        assertThat(inn.extras().wides() + inn.extras().noBalls() + inn.extras().byes() + inn.extras().legByes())
                .isEqualTo(inn.extras().total());
        int bowlerLegalSum = inn.bowlers().stream().mapToInt(b -> b.legalBalls()).sum();
        assertThat(bowlerLegalSum).isEqualTo(inn.legalBalls());
        int bowlerWicketsSum = inn.bowlers().stream().mapToInt(b -> b.wickets()).sum();
        assertThat(bowlerWicketsSum).isEqualTo(inn.wickets());
        assertThat(inn.fallOfWickets()).hasSize(inn.wickets());
    }

    @Test
    void computesTotalsExtrasBatterAndBowlerStatsCorrectly() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId, true, 5);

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
                // seq 50: Wicket legal dot ball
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

    @Test
    void fullScorecardComputesMaidensByCricketRulesAndHonestDismissals() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId, false, 5);
        Instant now = Instant.now();
        List<BallEntity> balls = new ArrayList<>();
        long seq = 1;

        // Over 1 (BowlerA): 5 dots + 1 wicket with null wicketType -> MAIDEN, honest "out" dismissal.
        for (int b = 1; b <= 5; b++) {
            balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 1, b,
                    "Opener1", "BowlerA", "Opener2", 0, 0, ExtraType.NONE, false, null, null, true, now));
        }
        balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 1, 6,
                "Opener1", "BowlerA", "Opener2", 0, 0, ExtraType.NONE, true, null, "Opener1", true, now));

        // Over 2 (BowlerB): 4 dots + 1 bye + 1 leg-bye -> STILL A MAIDEN (byes/leg-byes not charged to bowler).
        for (int b = 1; b <= 4; b++) {
            balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 2, b,
                    "No3", "BowlerB", "Opener2", 0, 0, ExtraType.NONE, false, null, null, true, now));
        }
        balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 2, 5,
                "No3", "BowlerB", "Opener2", 0, 2, ExtraType.BYE, false, null, null, true, now));
        balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 2, 6,
                "No3", "BowlerB", "Opener2", 0, 1, ExtraType.LEG_BYE, false, null, null, true, now));

        // Over 3 (BowlerA): 1 wide + 6 legal dots -> NOT a maiden (wide charged to bowler).
        balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 3, 1,
                "No3", "BowlerA", "Opener2", 0, 1, ExtraType.WIDE, false, null, null, false, now));
        for (int b = 2; b <= 7; b++) {
            balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 3, b,
                    "No3", "BowlerA", "Opener2", 0, 0, ExtraType.NONE, false, null, null, true, now));
        }

        // Over 4 (BowlerB): 1 no-ball (0 bat runs) + 6 legal dots -> NOT a maiden (no-ball charged to bowler).
        balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 4, 1,
                "No3", "BowlerB", "Opener2", 0, 1, ExtraType.NO_BALL, false, null, null, false, now));
        for (int b = 2; b <= 7; b++) {
            balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 4, b,
                    "No3", "BowlerB", "Opener2", 0, 0, ExtraType.NONE, false, null, null, true, now));
        }

        // Over 5 (BowlerA): incomplete over (3 dot balls + 1 wicket with stored "CAUGHT") -> NOT a maiden.
        balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 5, 1,
                "No3", "BowlerA", "Opener2", 0, 0, ExtraType.NONE, false, null, null, true, now));
        balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 5, 2,
                "No3", "BowlerA", "Opener2", 4, 0, ExtraType.NONE, false, null, null, true, now));
        balls.add(new BallEntity(UUID.randomUUID(), "custom-1", runId, seq++, 1, 5, 3,
                "No3", "BowlerA", "Opener2", 0, 0, ExtraType.NONE, true, "CAUGHT", "No3", true, now));

        FullScorecardDto full = ScorecardCalculator.calculateFull(
                match, balls, List.of("Opener1", "Opener2", "No3", "No4"), List.of()
        );

        FullInningsDto inn1 = full.innings1();
        assertThat(inn1.started()).isTrue();
        assertInningsAccountingInvariant(inn1);
        assertThat(inn1.runs()).isEqualTo(9); // 2b + 1lb + 1w + 1nb + 4
        assertThat(inn1.extras().total()).isEqualTo(5);
        assertThat(inn1.yetToBat()).containsExactly("No4");

        // Dismissals never invent wicket type or catcher names.
        var opener1 = inn1.batters().stream().filter(b -> b.name().equals("Opener1")).findFirst().orElseThrow();
        assertThat(opener1.out()).isTrue();
        assertThat(opener1.dismissal()).isEqualTo("out");

        var no3 = inn1.batters().stream().filter(b -> b.name().equals("No3")).findFirst().orElseThrow();
        assertThat(no3.out()).isTrue();
        assertThat(no3.dismissal()).isEqualTo("caught");

        var opener2 = inn1.batters().stream().filter(b -> b.name().equals("Opener2")).findFirst().orElseThrow();
        assertThat(opener2.out()).isFalse();
        assertThat(opener2.dismissal()).isEqualTo("not out");

        // Maidens strictly follow cricket laws.
        var bowA = inn1.bowlers().stream().filter(b -> b.name().equals("BowlerA")).findFirst().orElseThrow();
        assertThat(bowA.maidens()).isEqualTo(1);       // over 1 only
        assertThat(bowA.runsConceded()).isEqualTo(5);  // 1w + 4
        assertThat(bowA.wickets()).isEqualTo(2);

        var bowB = inn1.bowlers().stream().filter(b -> b.name().equals("BowlerB")).findFirst().orElseThrow();
        assertThat(bowB.maidens()).isEqualTo(1);       // over 2 only (byes/leg-byes ignored; over 4 had no-ball)
        assertThat(bowB.runsConceded()).isEqualTo(1);  // 1nb only (2b + 1lb ignored)

        // Fall of wickets captures cumulative score, overs, batter, and stored wicket type (or null).
        assertThat(inn1.fallOfWickets()).hasSize(2);
        assertThat(inn1.fallOfWickets().get(0).wicketNumber()).isEqualTo(1);
        assertThat(inn1.fallOfWickets().get(0).score()).isEqualTo(0);
        assertThat(inn1.fallOfWickets().get(0).over()).isEqualTo("1.0");
        assertThat(inn1.fallOfWickets().get(0).batter()).isEqualTo("Opener1");
        assertThat(inn1.fallOfWickets().get(0).wicketType()).isNull();

        assertThat(inn1.fallOfWickets().get(1).wicketNumber()).isEqualTo(2);
        assertThat(inn1.fallOfWickets().get(1).score()).isEqualTo(9);
        assertThat(inn1.fallOfWickets().get(1).over()).isEqualTo("4.3");
        assertThat(inn1.fallOfWickets().get(1).batter()).isEqualTo("No3");
        assertThat(inn1.fallOfWickets().get(1).wicketType()).isEqualTo("CAUGHT");

        // Innings 2 has not started yet.
        assertThat(full.activeInnings()).isEqualTo(1);
        assertThat(full.innings2().started()).isFalse();
        assertThat(full.innings2().batters()).isEmpty();
        assertThat(full.innings2().bowlers()).isEmpty();
        assertThat(full.innings2().fallOfWickets()).isEmpty();
        assertThat(full.innings2().yetToBat()).isEmpty();
        assertThat(full.innings2().runs()).isZero();
    }

    @Test
    void batterRunsPlusExtrasEqualTotalAcrossBothInningsOfSimulatedMatch() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId, true, 20);
        CricketEngine.State state = CricketEngine.initialState(20);
        Random random = new Random(20261225L);
        List<BallEntity> balls = new ArrayList<>();
        Instant now = Instant.now();
        long seq = 1;

        while (!state.matchEnded()) {
            CricketEngine.StepResult step = CricketEngine.nextDelivery(state, random);
            var g = step.ball();
            balls.add(new BallEntity(
                    UUID.randomUUID(), "demo", runId, seq++, g.innings(), g.over(), g.ballInOver(),
                    g.batter(), g.bowler(), g.nonStriker(), g.runsBat(), g.extras(), g.extraType(),
                    g.wicket(), g.wicketType(), g.dismissedBatter(), g.isLegal(), now
            ));
            state = step.nextState();
        }

        FullScorecardDto full = ScorecardCalculator.calculateFull(match, balls);

        assertThat(full.innings1().started()).isTrue();
        assertThat(full.innings2().started()).isTrue();
        assertThat(full.activeInnings()).isEqualTo(2);
        assertThat(full.target()).isEqualTo(full.innings1().runs() + 1);

        assertInningsAccountingInvariant(full.innings1());
        assertInningsAccountingInvariant(full.innings2());

        // Demo match knows full 11-player roster, so batters + yetToBat == 11 in each innings.
        assertThat(full.innings1().batters().size() + full.innings1().yetToBat().size())
                .isEqualTo(CricketEngine.TEAM_A_BATTERS.size());
        assertThat(full.innings2().batters().size() + full.innings2().yetToBat().size())
                .isEqualTo(CricketEngine.TEAM_B_BATTERS.size());

        // Non-demo match without stored rosters must return empty yetToBat (never invent players).
        MatchEntity nonDemo = createMatch(runId, false, 20);
        FullScorecardDto nonDemoFull = ScorecardCalculator.calculateFull(nonDemo, balls);
        assertThat(nonDemoFull.innings1().yetToBat()).isEmpty();
        assertThat(nonDemoFull.innings2().yetToBat()).isEmpty();
    }
}
