package com.krikbuzz.live.ai;

import com.krikbuzz.live.ai.AiDtos.AskRequest;
import com.krikbuzz.live.ai.MatchStatsQueryService.QueryType;
import com.krikbuzz.live.auth.AuthenticatedUser;
import com.krikbuzz.live.auth.Role;
import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.MatchRepository;
import com.krikbuzz.live.match.MatchStatus;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AskBugFixesTest {

    private static MatchEntity createMatch(UUID runId) {
        try {
            var ctor = MatchEntity.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            MatchEntity m = ctor.newInstance();
            ReflectionTestUtils.setField(m, "id", "demo");
            ReflectionTestUtils.setField(m, "title", "Mumbai Mavericks vs Bengaluru Blazers");
            ReflectionTestUtils.setField(m, "teamA", "Mumbai Mavericks");
            ReflectionTestUtils.setField(m, "teamB", "Bengaluru Blazers");
            ReflectionTestUtils.setField(m, "status", MatchStatus.LIVE);
            ReflectionTestUtils.setField(m, "oversLimit", 20);
            ReflectionTestUtils.setField(m, "currentRunId", runId);
            ReflectionTestUtils.setField(m, "runNumber", 1L);
            ReflectionTestUtils.setField(m, "lastSeq", 20L);
            ReflectionTestUtils.setField(m, "innings", 1);
            ReflectionTestUtils.setField(m, "demo", true);
            return m;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static BallEntity ball(UUID runId, long seq, int inn, int over, int bio,
                                   String bat, String bowl, String nonStrike,
                                   int runsBat, int extras, ExtraType type, boolean wicket) {
        return new BallEntity(
                UUID.randomUUID(), "demo", runId, seq, inn, over, bio,
                bat, bowl, nonStrike, runsBat, extras, type,
                wicket, wicket ? "BOWLED" : null, wicket ? bat : null,
                type.isLegalDelivery(), Instant.now()
        );
    }

    private static AskMatchService serviceWith(MatchEntity match, List<BallEntity> balls, LlmClient llm) {
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        AskRateLimiter limiter = mock(AskRateLimiter.class);
        when(matchRepo.findById("demo")).thenReturn(Optional.of(match));
        when(ballRepo.findByMatchIdAndRunIdOrderBySeqAsc("demo", match.getCurrentRunId())).thenReturn(balls);
        when(limiter.allow(any())).thenReturn(true);
        LlmProperties props = new LlmProperties("gemini", "gemini-3.5-flash-lite", "fake-key", "", 4000, 4000, 15, 10, 450, 350);
        return new AskMatchService(matchRepo, ballRepo, limiter, llm, props, new ObjectMapper());
    }

    private static AuthenticatedUser fan() {
        return new AuthenticatedUser(UUID.randomUUID(), "fan@example.com", "Fan", Role.FAN);
    }

    @Test
    void targetInInningsOneReturnsFixedTemplateWithoutLlmPhrasing() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId);
        List<BallEntity> balls = List.of(
                ball(runId, 1, 1, 1, 1, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 4, 0, ExtraType.NONE, false),
                ball(runId, 2, 1, 1, 2, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 2, 0, ExtraType.NONE, false)
        );
        LlmClient llm = mock(LlmClient.class);
        when(llm.isEnabled()).thenReturn(true);
        when(llm.complete(contains("router"), any(), any(), any())).thenReturn("{\"query\":\"TARGET\",\"player\":null}");

        var resp = serviceWith(match, balls, llm).ask("demo", fan(), new AskRequest("Jeetne ke liye kitne run chahiye?"));

        assertThat(resp.answer()).isEqualTo("No target is set yet because the 1st innings is still in progress (6/0 in 0.2 overs).");
        verify(llm, never()).complete(contains("concise cricket match assistant"), any(), any(), any());
    }

    @Test
    void foursAndSixesUseFixedTemplateNamingSpecificInningsWithoutLlmPhrasing() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId);
        List<BallEntity> balls = List.of(
                ball(runId, 1, 1, 1, 1, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 4, 0, ExtraType.NONE, false),
                ball(runId, 2, 2, 1, 1, "Ishaan Reddy", "Harsh Malhotra", "Advait Menon", 4, 0, ExtraType.NONE, false),
                ball(runId, 3, 2, 1, 2, "Ishaan Reddy", "Harsh Malhotra", "Advait Menon", 4, 0, ExtraType.NONE, false),
                ball(runId, 4, 2, 1, 3, "Ishaan Reddy", "Harsh Malhotra", "Advait Menon", 6, 0, ExtraType.NONE, false)
        );
        LlmClient llm = mock(LlmClient.class);
        when(llm.isEnabled()).thenReturn(true);
        when(llm.complete(contains("router"), contains("chauke"), any(), any())).thenReturn("{\"query\":\"FOURS\",\"player\":null}");
        when(llm.complete(contains("router"), contains("chakke"), any(), any())).thenReturn("{\"query\":\"SIXES\",\"player\":null}");

        AskMatchService svc = serviceWith(match, balls, llm);
        var fours = svc.ask("demo", fan(), new AskRequest("Kitne chauke lage?"));
        var sixes = svc.ask("demo", fan(), new AskRequest("Kitne chakke lage?"));

        assertThat(fours.answer()).isEqualTo("2 fours have been hit so far in the 2nd innings.");
        assertThat(sixes.answer()).isEqualTo("1 six has been hit so far in the 2nd innings.");
        verify(llm, never()).complete(contains("concise cricket match assistant"), any(), any(), any());
    }

    @Test
    void lastOverPrefersLastCompletedOverAndLabelsTeamRunsWithoutLlmPhrasing() {
        UUID runId = UUID.randomUUID();
        MatchEntity match = createMatch(runId);
        List<BallEntity> balls = new ArrayList<>();
        // Over 1 completed (6 legal balls): 4 bat + 2 bye = 6 team runs, 1 wicket
        for (int b = 1; b <= 4; b++) {
            balls.add(ball(runId, b, 1, 1, b, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 1, 0, ExtraType.NONE, false));
        }
        balls.add(ball(runId, 5, 1, 1, 5, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 0, 2, ExtraType.BYE, false));
        balls.add(ball(runId, 6, 1, 1, 6, "Aarav Sharma", "Omkar Pawar", "Rohan Deshmukh", 0, 0, ExtraType.NONE, true));
        // Over 2 in progress (only 2 legal balls)
        balls.add(ball(runId, 7, 1, 2, 1, "Vikram Nair", "Sameer Khan", "Rohan Deshmukh", 6, 0, ExtraType.NONE, false));
        balls.add(ball(runId, 8, 1, 2, 2, "Vikram Nair", "Sameer Khan", "Rohan Deshmukh", 0, 0, ExtraType.NONE, false));

        LlmClient llm = mock(LlmClient.class);
        when(llm.isEnabled()).thenReturn(true);
        when(llm.complete(contains("router"), any(), any(), any())).thenReturn("{\"query\":\"LAST_OVER\",\"player\":null}");

        var resp = serviceWith(match, balls, llm).ask("demo", fan(), new AskRequest("Last over mein kitne run aaye?"));

        assertThat(resp.answer()).isEqualTo("Last completed over (Over 1, bowled by Omkar Pawar): 6 team runs and 1 wicket.");
        verify(llm, never()).complete(contains("concise cricket match assistant"), any(), any(), any());

        // When no over is completed yet, report the current over in progress.
        List<BallEntity> inProgressOnly = balls.subList(0, 3);
        var inProgResp = serviceWith(match, inProgressOnly, llm).ask("demo", fan(), new AskRequest("Last over mein kitne run aaye?"));
        assertThat(inProgResp.answer()).isEqualTo("Current over in progress (Over 1, bowled by Omkar Pawar, 3 legal balls): 3 team runs and 0 wickets.");
    }

    @Test
    void hinglishFallbackKeywordsRouteAllMissingQueryTypes() {
        Set<String> players = Set.of("Aarav Sharma", "Omkar Pawar");

        assertThat(AskMatchService.fallbackPlan("Sabse zyada run kisne banaye?", players).type()).isEqualTo(QueryType.TOP_SCORER);
        assertThat(AskMatchService.fallbackPlan("Kitne chauke lage?", players).type()).isEqualTo(QueryType.FOURS);
        assertThat(AskMatchService.fallbackPlan("Ek chauka mara kya?", players).type()).isEqualTo(QueryType.FOURS);
        assertThat(AskMatchService.fallbackPlan("Kitne chakke lage?", players).type()).isEqualTo(QueryType.SIXES);
        assertThat(AskMatchService.fallbackPlan("Pichle over mein kitne run?", players).type()).isEqualTo(QueryType.LAST_OVER);
        assertThat(AskMatchService.fallbackPlan("Jeetne ke liye kitne run chahiye?", players).type()).isEqualTo(QueryType.TARGET);
    }
}
