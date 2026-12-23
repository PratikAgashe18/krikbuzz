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
        assertThat(lastOver.templateAnswer()).contains("Over 1").contains("Omkar Pawar").contains("14 runs").contains("1 wicket");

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
