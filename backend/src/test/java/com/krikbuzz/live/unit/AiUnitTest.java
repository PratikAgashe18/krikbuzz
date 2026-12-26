package com.krikbuzz.live.unit;

import com.krikbuzz.live.ai.AiDtos.CommentaryEvent;
import com.krikbuzz.live.ai.AiProperties;
import com.krikbuzz.live.ai.CommentaryService;
import com.krikbuzz.live.ai.FactVerifier;
import com.krikbuzz.live.ai.LlmClient;
import com.krikbuzz.live.ai.LlmException;
import com.krikbuzz.live.ai.LlmPriority;
import com.krikbuzz.live.ai.LlmProperties;
import com.krikbuzz.live.ai.MatchStatsQueryService;
import com.krikbuzz.live.ai.MatchStatsQueryService.InningsStatsResult;
import com.krikbuzz.live.ai.MatchStatsQueryService.QueryResult;
import com.krikbuzz.live.ai.MatchStatsQueryService.QueryType;
import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.match.MatchDtos.BallDto;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.MatchStatus;
import com.krikbuzz.live.realtime.MatchEventPublisher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiUnitTest {

    @Test
    void factVerifierAcceptsGroundedTextAndRejectsInventedNumbersOrWrongPlayers() {
        Set<String> nums = Set.of("4", "1", "2", "1.2", "0");
        Set<String> allowed = Set.of("Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh");
        Set<String> required = Set.of("Aarav Sharma");

        assertThat(FactVerifier.verify(
                "Aarav Sharma crunches Omkar Pawar for 4 runs in over 1.2!", nums, allowed, required))
                .isTrue();

        // Invented number (52)
        assertThat(FactVerifier.verify(
                "Aarav Sharma hits 4 and moves to 52!", nums, allowed, required))
                .isFalse();

        // Wrong roster player (Ishaan Reddy not in allowed)
        assertThat(FactVerifier.verify(
                "Aarav Sharma watches Ishaan Reddy applaud the 4!", nums, allowed, required))
                .isFalse();

        // Disallowed surname only
        assertThat(FactVerifier.verify(
                "Aarav Sharma beats Reddy for 4 runs.", nums, allowed, required))
                .isFalse();

        // Missing required batter name
        assertThat(FactVerifier.verify(
                "Stunning cover drive for 4 runs off Omkar Pawar!", nums, allowed, required))
                .isFalse();
    }

    @Test
    void factVerifierRejectsInventedWordNumbersOrdinalsAndMilestonePlurals() {
        Set<String> nums = Set.of("1", "2", "4", "1.4", "0");
        Set<String> allowed = Set.of("Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh");
        Set<String> required = Set.of("Aarav Sharma");

        // Invented word-numbers (cardinals, compounds, cricket scoring terms)
        assertThat(FactVerifier.verify("Aarav Sharma hits twenty off Omkar Pawar!", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma reaches thirty-five runs.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma moves to forty two.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma brings up one hundred!", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma celebrates a half-century.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma raises his century.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma smashes a dozen runs.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma faces a hat-trick ball.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Omkar Pawar is on a fifer as Aarav Sharma defends.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma launches it for six!", nums, allowed, required)).isFalse();

        // Word ordinals not allowed or referring to unverified claims
        assertThat(FactVerifier.verify("Aarav Sharma watches the third ball.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma faces the second innings.", Set.of("1", "0"), allowed, required)).isFalse();

        // Digit ordinals ("4th", "1st", "3rd") and attached suffixes ("100s", "50s", "5fer", "140kph", "2x")
        assertThat(FactVerifier.verify("Aarav Sharma gets his 4th boundary.", Set.of("1", "2", "0"), allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma watches the 3rd ball.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma scores 100s for fun.", nums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma collects 50s easily.", nums, allowed, required)).isFalse();
        // Even if team runs literally equals 100 or 50, milestone plurals "100s"/"50s" must still fail!
        assertThat(FactVerifier.verify(
                "Aarav Sharma hits 100s regularly.", Set.of("100", "50", "1"), allowed, required)).isFalse();
        assertThat(FactVerifier.verify(
                "Aarav Sharma hits 50s regularly.", Set.of("100", "50", "1"), allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Omkar Pawar takes a 5fer against Aarav Sharma.", Set.of("5", "1"), allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma faces a 140kph thunderbolt.", Set.of("140", "1"), allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma hits 2x boundaries.", Set.of("2", "1"), allowed, required)).isFalse();

        // Orphan ordinal ("his 4th!") and wrong ordinal noun when structured ball facts are present
        BallDto wideBall = new BallDto(
                "ball", "demo", UUID.randomUUID(), 20, 1, 2, 4,
                "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh",
                0, 1, "WIDE", false, true, Instant.now()
        );
        var wideFacts = MatchStatsQueryService.ballFacts(wideBall);
        var wideNums = MatchStatsQueryService.ballAllowedNumbers(wideBall);
        assertThat(FactVerifier.verify("Aarav Sharma celebrates his 4th!", wideFacts, wideNums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma falls for the 4th wicket!", wideFacts, wideNums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma watches his 4th time wide.", wideFacts, wideNums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma hits 4s off Omkar Pawar.", wideFacts, wideNums, allowed, required)).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma watches the fourth ball of over 2.", wideFacts, wideNums, allowed, required)).isTrue();
    }

    @Test
    void factVerifierRejectsCorrectNumbersUsedInTheWrongPlace() {
        Set<String> players = Set.of("Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", "Mumbai Mavericks");

        // 1. Single ball: innings=1, over=2, ballInOver=4, runsBat=0, extras=1, extraType=WIDE, total=1
        BallDto wideBall = new BallDto(
                "ball", "demo", UUID.randomUUID(), 21, 1, 2, 4,
                "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh",
                0, 1, "WIDE", false, false, Instant.now()
        );
        var bFacts = MatchStatsQueryService.ballFacts(wideBall);
        var bNums = MatchStatsQueryService.ballAllowedNumbers(wideBall);
        assertThat(FactVerifier.verify("Aarav Sharma hammers Omkar Pawar for 4 runs in over 2.4.", bFacts, bNums, players, Set.of("Aarav Sharma"))).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma hammers Omkar Pawar for four runs in over 2.4.", bFacts, bNums, players, Set.of("Aarav Sharma"))).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma takes 2 runs off Omkar Pawar.", bFacts, bNums, players, Set.of("Aarav Sharma"))).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma loses 1 wicket to Omkar Pawar.", bFacts, bNums, players, Set.of("Aarav Sharma"))).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma watches ball 2 of over 4 from Omkar Pawar.", bFacts, bNums, players, Set.of("Aarav Sharma"))).isFalse();

        // 2. SCORE (159/6 in 16.3 overs, innings 1)
        var scoreFacts = java.util.Map.<String, Object>of(
                "team", "Mumbai Mavericks", "runs", 159, "wickets", 6, "overs", "16.3", "innings", 1);
        var scoreNums = Set.of("159", "6", "16.3", "1");
        assertThat(FactVerifier.verify("Mumbai Mavericks are 6/159 in 16.3 overs.", scoreFacts, scoreNums, Set.of("Mumbai Mavericks"), Set.of())).isFalse();
        assertThat(FactVerifier.verify("Mumbai Mavericks have lost 159 wickets in 6 overs.", scoreFacts, scoreNums, Set.of("Mumbai Mavericks"), Set.of())).isFalse();
        assertThat(FactVerifier.verify("Mumbai Mavericks stand at 159/6 after 16.3 overs in innings 1.", scoreFacts, scoreNums, Set.of("Mumbai Mavericks"), Set.of())).isTrue();

        // 3. TOP_SCORER / BATTER_RUNS (11 runs off 3 balls, 1 four, 1 six, innings 1)
        var batFacts = java.util.Map.<String, Object>of(
                "player", "Aarav Sharma", "runs", 11, "ballsFaced", 3, "fours", 1, "sixes", 1, "innings", 1);
        var batNums = Set.of("11", "3", "1");
        assertThat(FactVerifier.verify("Aarav Sharma scored 3 runs off 11 balls (1 four, 1 six).", batFacts, batNums, players, Set.of("Aarav Sharma"))).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma scored three runs off eleven balls.", batFacts, batNums, players, Set.of("Aarav Sharma"))).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma hit 11 fours off 3 balls.", batFacts, batNums, players, Set.of("Aarav Sharma"))).isFalse();
        assertThat(FactVerifier.verify("Aarav Sharma leads innings 1 with 11 runs from 3 balls (1 four, 1 six).", batFacts, batNums, players, Set.of("Aarav Sharma"))).isTrue();

        // 4. BOWLER_FIGURES (2/29 in 3.0 overs, economy 9.67)
        var bowlFacts = java.util.Map.<String, Object>of(
                "bowler", "Omkar Pawar", "wickets", 2, "runsConceded", 29, "overs", "3.0", "economy", "9.67");
        var bowlNums = Set.of("2", "29", "3.0", "9.67");
        assertThat(FactVerifier.verify("Omkar Pawar has figures of 29/2 in 3.0 overs (economy 9.67).", bowlFacts, bowlNums, players, Set.of("Omkar Pawar"))).isFalse();
        assertThat(FactVerifier.verify("Omkar Pawar has figures of 2/29 in 3.0 overs (economy 3.0).", bowlFacts, bowlNums, players, Set.of("Omkar Pawar"))).isFalse();
        assertThat(FactVerifier.verify("Omkar Pawar took 2/29 in 3.0 overs at an economy of 9.67.", bowlFacts, bowlNums, players, Set.of("Omkar Pawar"))).isTrue();

        // 5. EXTRAS (total=11, wides=3, noBalls=1, byes=0, legByes=7)
        var extFacts = java.util.Map.<String, Object>of("total", 11, "wides", 3, "noBalls", 1, "byes", 0, "legByes", 7);
        var extNums = Set.of("11", "3", "1", "0", "7");
        assertThat(FactVerifier.verify("Extras total 11 (wides: 7, no-balls: 0, byes: 3, leg-byes: 1).", extFacts, extNums, Set.of(), Set.of())).isFalse();
        assertThat(FactVerifier.verify("There have been 11 extras: 3 wides, 1 no-ball, 0 byes, and 7 leg-byes.", extFacts, extNums, Set.of(), Set.of())).isTrue();

        // 6. TARGET (target=180, requiredRuns=12)
        var tgtFacts = java.util.Map.<String, Object>of("target", 180, "requiredRuns", 12, "team", "Mumbai Mavericks");
        var tgtNums = Set.of("180", "12");
        assertThat(FactVerifier.verify("Mumbai Mavericks need 180 more runs to reach the target of 12.", tgtFacts, tgtNums, players, Set.of())).isFalse();
        assertThat(FactVerifier.verify("Mumbai Mavericks need 12 more runs to reach the target of 180.", tgtFacts, tgtNums, players, Set.of())).isTrue();

        // 7. LAST_OVER (over=5, runs=14, wickets=1)
        var overFacts = java.util.Map.<String, Object>of("over", 5, "bowler", "Omkar Pawar", "runs", 14, "wickets", 1);
        var overNums = Set.of("5", "14", "1");
        assertThat(FactVerifier.verify("In over 14, Omkar Pawar conceded 5 runs and took 1 wicket.", overFacts, overNums, players, Set.of("Omkar Pawar"))).isFalse();
        assertThat(FactVerifier.verify("In over 5, Omkar Pawar conceded 14 runs and took 1 wicket.", overFacts, overNums, players, Set.of("Omkar Pawar"))).isTrue();
    }

    @Test
    void factVerifierAcceptsAllGeneratedTemplatesAndValidNaturalCommentary() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId);
        List<BallEntity> balls = List.of(
                ball(runId, 1, 1, 1, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 4, 0, ExtraType.NONE, false, true),
                ball(runId, 2, 1, 2, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 0, 1, ExtraType.WIDE, false, false),
                ball(runId, 3, 1, 3, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 6, 0, ExtraType.NONE, false, true),
                ball(runId, 4, 1, 4, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 1, 0, ExtraType.NONE, false, true),
                ball(runId, 5, 1, 5, "Rohan Deshmukh", "Omkar Pawar", "Aarav Sharma", 2, 0, ExtraType.NONE, true, true)
        );

        for (QueryType qt : QueryType.values()) {
            String player = (qt == QueryType.BATTER_RUNS) ? "Aarav Sharma"
                    : (qt == QueryType.BOWLER_FIGURES) ? "Omkar Pawar" : null;
            QueryResult qr = MatchStatsQueryService.execute(qt, player, match, balls);
            if (qt == QueryType.UNSUPPORTED) continue;
            assertThat(FactVerifier.verify(
                    qr.templateAnswer(), qr.facts(), qr.allowedNumbers(), qr.allowedNames(), qr.requiredNames()))
                    .as("Template for %s should pass FactVerifier: %s", qt, qr.templateAnswer())
                    .isTrue();
        }

        InningsStatsResult summary = MatchStatsQueryService.computeInningsSummaryStats(match, 1, balls);
        for (String h : summary.templateHighlights()) {
            assertThat(FactVerifier.verify(
                    h, summary.verifierFacts(), summary.allowedNumbers(), summary.allowedNames(), Set.of()))
                    .as("Summary highlight should pass FactVerifier: %s", h)
                    .isTrue();
        }
        // Swapped bowling figures & swapped batter runs/balls in summary highlights must fail
        assertThat(FactVerifier.verify(
                "Best bowling: Omkar Pawar took 13/1 in 0.4 overs (1 extra conceded).",
                summary.verifierFacts(), summary.allowedNumbers(), summary.allowedNames(), Set.of()))
                .isFalse();
        assertThat(FactVerifier.verify(
                "Top scorer: Aarav Sharma made 3 off 11 balls (1 four, 1 six).",
                summary.verifierFacts(), summary.allowedNumbers(), summary.allowedNames(), Set.of()))
                .isFalse();

        // Valid natural commentary using pronoun "one" in innings 2 (where "1" is not in allowedNumbers)
        BallDto inn2Ball = new BallDto(
                "ball", "demo", runId, 30, 2, 4, 3,
                "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh",
                4, 0, "NONE", false, true, Instant.now()
        );
        var cFacts = MatchStatsQueryService.ballFacts(inn2Ball);
        var cNums = MatchStatsQueryService.ballAllowedNumbers(inn2Ball);
        Set<String> cNames = Set.of("Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh");
        assertThat(FactVerifier.verify(
                "Aarav Sharma crunches this one off Omkar Pawar for 4 runs in over 4.3!",
                cFacts, cNums, cNames, Set.of("Aarav Sharma")))
                .isTrue();
        assertThat(FactVerifier.verify(
                "Aarav Sharma drives another one past fielders for four!",
                cFacts, cNums, cNames, Set.of("Aarav Sharma")))
                .isTrue();
        assertThat(FactVerifier.verify(
                "Aarav Sharma watches ball 3 of over 4 go for 4 runs.",
                cFacts, cNums, cNames, Set.of("Aarav Sharma")))
                .isTrue();
    }

    @Test
    void commentaryFallsBackToTemplateOnInventedNumberWrongPlayerTimeoutAndQuota() {
        UUID runId = UUID.randomUUID();
        BallDto ball = new BallDto(
                "ball", "demo", runId, 10, 1, 1, 4,
                "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh",
                4, 0, "NONE", false, true, Instant.now()
        );

        AiProperties aiProps = new AiProperties(false, 16, 8, 5, 60_000L);
        LlmProperties llmProps = new LlmProperties("gemini", "gemini-3.5-flash-lite", "k", "", 1000, 1000, 10, 4, 1000, 200);

        // 1. Invented number -> template fallback
        LlmClient inventedLlm = mock(LlmClient.class);
        when(inventedLlm.isEnabled()).thenReturn(true);
        when(inventedLlm.complete(anyString(), anyString(), eq(LlmPriority.BACKGROUND), any()))
                .thenReturn("Aarav Sharma hits 4 to bring up his 50!");
        JdbcTemplate jdbc1 = mockJdbcUnset();
        MatchEventPublisher pub1 = mock(MatchEventPublisher.class);
        CommentaryService s1 = new CommentaryService(aiProps, llmProps, inventedLlm, jdbc1, pub1);
        String out1 = s1.generateAndStore(ball);
        assertThat(out1).contains("FOUR!").contains("Aarav Sharma").doesNotContain("50");
        assertThat(s1.getStats().templateVerifyCount()).isEqualTo(1);
        assertThat(s1.getStats().modelCount()).isZero();
        verify(pub1).publishAfterCommit(eq("demo"), any(CommentaryEvent.class));

        // 2. Wrong player -> template fallback
        LlmClient wrongPlayerLlm = mock(LlmClient.class);
        when(wrongPlayerLlm.isEnabled()).thenReturn(true);
        when(wrongPlayerLlm.complete(anyString(), anyString(), eq(LlmPriority.BACKGROUND), any()))
                .thenReturn("Aarav Sharma blasts Sameer Khan for 4!");
        CommentaryService s2 = new CommentaryService(aiProps, llmProps, wrongPlayerLlm, mockJdbcUnset(), mock(MatchEventPublisher.class));
        String out2 = s2.generateAndStore(ball);
        assertThat(out2).contains("Omkar Pawar").doesNotContain("Sameer Khan");
        assertThat(s2.getStats().templateVerifyCount()).isEqualTo(1);

        // 3. Timeout -> template fallback
        LlmClient timeoutLlm = mock(LlmClient.class);
        when(timeoutLlm.isEnabled()).thenReturn(true);
        when(timeoutLlm.complete(anyString(), anyString(), eq(LlmPriority.BACKGROUND), any()))
                .thenThrow(new LlmException(LlmException.Reason.TIMEOUT, "timed out"));
        CommentaryService s3 = new CommentaryService(aiProps, llmProps, timeoutLlm, mockJdbcUnset(), mock(MatchEventPublisher.class));
        String out3 = s3.generateAndStore(ball);
        assertThat(out3).contains("FOUR!");
        assertThat(s3.getStats().templateErrorCount()).isEqualTo(1);

        // 4. Quota exhausted -> template fallback counted under budget
        LlmClient quotaLlm = mock(LlmClient.class);
        when(quotaLlm.isEnabled()).thenReturn(true);
        when(quotaLlm.complete(anyString(), anyString(), eq(LlmPriority.BACKGROUND), any()))
                .thenThrow(new LlmException(LlmException.Reason.BUDGET_EXHAUSTED, "rpm budget exhausted"));
        CommentaryService s4 = new CommentaryService(aiProps, llmProps, quotaLlm, mockJdbcUnset(), mock(MatchEventPublisher.class));
        String out4 = s4.generateAndStore(ball);
        assertThat(out4).contains("FOUR!");
        assertThat(s4.getStats().templateBudgetCount()).isEqualTo(1);

        // 5. Valid LLM line passes verification and is never duplicated when commentary already exists
        LlmClient okLlm = mock(LlmClient.class);
        when(okLlm.isEnabled()).thenReturn(true);
        when(okLlm.complete(anyString(), anyString(), eq(LlmPriority.BACKGROUND), any()))
                .thenReturn("Aarav Sharma drives Omkar Pawar crisply for 4 runs!");
        JdbcTemplate jdbcAlready = mock(JdbcTemplate.class);
        when(jdbcAlready.query(anyString(), ArgumentMatchers.<RowMapper<String>>any(), eq("demo"), anyLong()))
                .thenReturn(List.of("Existing line"));
        MatchEventPublisher pubAlready = mock(MatchEventPublisher.class);
        CommentaryService s5 = new CommentaryService(aiProps, llmProps, okLlm, jdbcAlready, pubAlready);
        assertThat(s5.generateAndStore(ball)).isEqualTo("Existing line");
        verify(okLlm, never()).complete(anyString(), anyString(), any(), any());
        verify(pubAlready, never()).publishAfterCommit(anyString(), any());
    }

    @Test
    void matchStatsQueriesComputeExactTopScorerExtrasLastOverAndSummaryHighlights() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId);
        List<BallEntity> balls = List.of(
                ball(runId, 1, 1, 1, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 4, 0, ExtraType.NONE, false, true),
                ball(runId, 2, 1, 2, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 0, 1, ExtraType.WIDE, false, false),
                ball(runId, 3, 1, 3, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 6, 0, ExtraType.NONE, false, true),
                ball(runId, 4, 1, 4, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 1, 0, ExtraType.NONE, false, true),
                ball(runId, 5, 1, 5, "Rohan Deshmukh", "Omkar Pawar", "Aarav Sharma", 2, 0, ExtraType.NONE, true, true)
        );

        QueryResult top = MatchStatsQueryService.execute(QueryType.TOP_SCORER, null, match, balls);
        assertThat(top.templateAnswer())
                .contains("Aarav Sharma")
                .contains("11 runs")
                .contains("3 balls")
                .contains("1 four")
                .contains("1 six")
                .doesNotContain("1 fours")
                .doesNotContain("1 sixes");

        QueryResult extras = MatchStatsQueryService.execute(QueryType.EXTRAS, null, match, balls);
        assertThat(extras.templateAnswer()).contains("Extras total 1").contains("wides: 1");

        QueryResult lastOver = MatchStatsQueryService.execute(QueryType.LAST_OVER, null, match, balls);
        assertThat(lastOver.templateAnswer())
                .contains("in progress")
                .contains("Over 1")
                .contains("Omkar Pawar")
                .contains("4 legal balls")
                .contains("14 team runs")
                .contains("1 wicket");

        QueryResult target = MatchStatsQueryService.execute(QueryType.TARGET, null, match, balls);
        assertThat(target.templateAnswer()).contains("No target is set yet");

        QueryResult refused = MatchStatsQueryService.execute(QueryType.UNSUPPORTED, null, match, balls);
        assertThat(refused.templateAnswer()).contains("current match data");

        InningsStatsResult summary = MatchStatsQueryService.computeInningsSummaryStats(match, 1, balls);
        assertThat(summary.runs()).isEqualTo(14);
        assertThat(summary.wickets()).isEqualTo(1);
        assertThat(summary.templateHighlights()).hasSize(3);
        assertThat(summary.templateHighlights().get(1))
                .contains("Aarav Sharma")
                .contains("11")
                .contains("1 four")
                .contains("1 six")
                .doesNotContain("1 fours")
                .doesNotContain("1 sixes");
        assertThat(summary.templateHighlights().get(2))
                .contains("1 extra conceded")
                .doesNotContain("1 extras");
    }

    @Test
    void commentarySkipsLlmWhenNoViewersAreConnectedAcrossInstances() {
        BallDto ball = new BallDto(
                "ball", "demo", UUID.randomUUID(), 12, 1, 2, 1,
                "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh",
                6, 0, "NONE", false, true, Instant.now()
        );
        AiProperties aiProps = new AiProperties(false, 16, 8, 5, 60_000L);
        LlmProperties llmProps = new LlmProperties("gemini", "gemini-3.5-flash-lite", "k", "", 1000, 1000, 10, 4, 1000, 200);
        LlmClient llm = mock(LlmClient.class);
        when(llm.isEnabled()).thenReturn(true);
        com.krikbuzz.live.realtime.MatchPresenceService presence =
                mock(com.krikbuzz.live.realtime.MatchPresenceService.class);
        when(presence.hasActiveViewers("demo")).thenReturn(false);

        CommentaryService service = new CommentaryService(
                aiProps, llmProps, llm, mockJdbcUnset(), mock(MatchEventPublisher.class), presence);
        String out = service.generateAndStore(ball);
        assertThat(out).contains("SIX!").contains("Aarav Sharma");
        assertThat(service.getStats().templateNoViewersCount()).isEqualTo(1);
        assertThat(service.getStats().modelCount()).isZero();
        verify(llm, never()).complete(anyString(), anyString(), any(), any());
    }

    @Test
    void inningsSummarySkipsLlmWithoutViewersOrDuringSharedCooldownAndStillStoresTemplate() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId);
        List<BallEntity> balls = List.of(
                ball(runId, 1, 1, 1, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 4, 0, ExtraType.NONE, false, true),
                ball(runId, 2, 1, 2, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 6, 0, ExtraType.NONE, false, true)
        );
        AiProperties aiProps = new AiProperties(false, 16, 8, 5, 60_000L);
        LlmProperties llmProps = new LlmProperties("gemini", "gemini-3.5-flash-lite", "k", "", 1000, 1000, 15, 10, 450, 350);
        LlmClient llm = mock(LlmClient.class);
        when(llm.isEnabled()).thenReturn(true);

        var matchRepo = mock(com.krikbuzz.live.match.MatchRepository.class);
        when(matchRepo.findById("demo")).thenReturn(java.util.Optional.of(match));
        var ballRepo = mock(com.krikbuzz.live.match.BallRepository.class);
        when(ballRepo.findByMatchIdAndRunIdAndInningsOrderBySeqAsc("demo", runId, 1)).thenReturn(balls);
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any(), any())).thenReturn(0);
        when(jdbc.update(anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        var publisher = mock(MatchEventPublisher.class);
        var presence = mock(com.krikbuzz.live.realtime.MatchPresenceService.class);
        when(presence.hasActiveViewers("demo")).thenReturn(false);
        var budget = new com.krikbuzz.live.ai.LlmBudgetManager(15, 10, 450, 350);

        var svc = new com.krikbuzz.live.ai.InningsSummaryService(
                aiProps, llmProps, llm, matchRepo, ballRepo, jdbc, publisher,
                new tools.jackson.databind.ObjectMapper(), presence, budget);
        var dto = svc.generateAndStore("demo", runId, 1);
        assertThat(dto).isNotNull();
        assertThat(dto.source()).isEqualTo("TEMPLATE");
        assertThat(dto.highlights()).hasSize(3);
        verify(llm, never()).complete(anyString(), anyString(), any(), any());
        verify(publisher).publishAfterCommit(eq("demo"), any());

        // Even WITH viewers, shared HTTP 429 cooldown skips LLM call
        when(presence.hasActiveViewers("demo")).thenReturn(true);
        budget.recordRateLimitCooldown(true);
        var dtoCooldown = svc.generateAndStore("demo", runId, 1);
        assertThat(dtoCooldown).isNotNull();
        assertThat(dtoCooldown.source()).isEqualTo("TEMPLATE");
        verify(llm, never()).complete(anyString(), anyString(), any(), any());
    }

    private MatchEntity createMatch(UUID runId) {
        try {
            var ctor = MatchEntity.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            MatchEntity m = ctor.newInstance();
            ReflectionTestUtils.setField(m, "id", "demo");
            ReflectionTestUtils.setField(m, "title", "Team A vs Team B");
            ReflectionTestUtils.setField(m, "teamA", "Team A");
            ReflectionTestUtils.setField(m, "teamB", "Team B");
            ReflectionTestUtils.setField(m, "status", MatchStatus.LIVE);
            ReflectionTestUtils.setField(m, "oversLimit", 5);
            ReflectionTestUtils.setField(m, "currentRunId", runId);
            ReflectionTestUtils.setField(m, "runNumber", 1L);
            ReflectionTestUtils.setField(m, "lastSeq", 5L);
            ReflectionTestUtils.setField(m, "innings", 1);
            ReflectionTestUtils.setField(m, "currentOver", 1);
            ReflectionTestUtils.setField(m, "ballInOver", 5);
            ReflectionTestUtils.setField(m, "demo", true);
            ReflectionTestUtils.setField(m, "updatedAt", Instant.now());
            return m;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private JdbcTemplate mockJdbcUnset() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<String>>any(), any(), any()))
                .thenReturn(java.util.Collections.singletonList(null));
        when(jdbc.update(anyString(), any(), any(), any())).thenReturn(1);
        return jdbc;
    }

    private BallEntity ball(
            UUID runId, long seq, int over, int ballInOver,
            String batter, String bowler, String nonStriker,
            int runsBat, int extras, ExtraType extraType, boolean wicket, boolean legal
    ) {
        return new BallEntity(
                UUID.randomUUID(), "demo", runId, seq, 1, over, ballInOver,
                batter, bowler, nonStriker, runsBat, extras, extraType,
                wicket, wicket ? "CAUGHT" : null, wicket ? batter : null, legal, Instant.now()
        );
    }
}
