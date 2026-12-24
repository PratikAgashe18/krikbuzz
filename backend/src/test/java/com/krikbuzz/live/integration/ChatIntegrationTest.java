package com.krikbuzz.live.integration;

import com.krikbuzz.live.ai.LlmClient;
import com.krikbuzz.live.ai.LlmException;
import com.krikbuzz.live.chat.ChatRateLimiter;
import com.krikbuzz.live.realtime.RealtimeHub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "krikbuzz.jwt.secret=integration-test-jwt-secret-key-at-least-32-bytes!",
                "krikbuzz.simulator.enabled=false",
                "krikbuzz.realtime.redis-listener-enabled=true",
                "krikbuzz.realtime.reconcile-interval-ms=60000",
                "krikbuzz.predictions.recovery-enabled=false",
                "krikbuzz.llm.timeout-ms=2000"
        }
)
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ChatIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @LocalServerPort private int port;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ChatRateLimiter chatRateLimiter;
    @Autowired private org.springframework.data.redis.core.StringRedisTemplate redisTemplate;
    @Autowired private RealtimeHub realtimeHub;

    @MockitoBean
    private LlmClient llmClient;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeEach
    void setup() {
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 'chat-%'");
        when(llmClient.isEnabled()).thenReturn(true);
        when(llmClient.complete(anyString(), anyString(), any(), any())).thenReturn("ALLOW");
    }

    @Test
    void enforcesAuthValidationAnd404() throws Exception {
        mockMvc.perform(post("/api/matches/demo/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"hi\"}"))
                .andExpect(status().isUnauthorized());

        AuthUser u = signup("chat-val-" + UUID.randomUUID() + "@example.com", "Val Fan");

        mockMvc.perform(post("/api/matches/missing/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"hi\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"   \"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"%s\"}".formatted("x".repeat(301))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"%s\"}".formatted("x".repeat(300))))
                .andExpect(status().isCreated());
    }

    @Test
    void normalMessageIsSavedAndBroadcastWhileAbusiveReturns422AndIsNotSavedOrBroadcast() throws Exception {
        AuthUser u = signup("chat-mod-" + UUID.randomUUID() + "@example.com", "Chat Fan");

        List<String> wsEvents = new CopyOnWriteArrayList<>();
        CountDownLatch chatLatch = new CountDownLatch(1);
        WebSocket ws = httpClient.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=demo"), new WebSocket.Listener() {
                    private final StringBuilder sb = new StringBuilder();
                    @Override public void onOpen(WebSocket w) { w.request(1); }
                    @Override public CompletionStage<?> onText(WebSocket w, CharSequence d, boolean last) {
                        sb.append(d);
                        if (last) {
                            String txt = sb.toString();
                            sb.setLength(0);
                            wsEvents.add(txt);
                            if (txt.contains("\"type\":\"chat\"")) chatLatch.countDown();
                        }
                        w.request(1);
                        return null;
                    }
                }).get(5, TimeUnit.SECONDS);

        long dl = System.currentTimeMillis() + 3000;
        while (realtimeHub.connectedClientCount("demo") < 1 && System.currentTimeMillis() < dl) {
            Thread.sleep(15);
        }

        // Abusive via blocklist (Hinglish) -> 422, not saved, not broadcast
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"tu bhenchod hai\"}"))
                .andExpect(status().isUnprocessableEntity());

        // Abusive via mocked LLM -> 422, not saved, not broadcast
        when(llmClient.complete(anyString(), anyString(), any(), any())).thenReturn("BLOCK");
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"targeted harassment message\"}"))
                .andExpect(status().isUnprocessableEntity());

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM chat_messages", Integer.class)).isZero();

        // LLM fails -> fallback allows normal cricket message, broadcasts over WS
        when(llmClient.complete(anyString(), anyString(), any(), any()))
                .thenThrow(new LlmException(LlmException.Reason.TIMEOUT, "timeout"));
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"What a fantastic cover drive!\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("chat"))
                .andExpect(jsonPath("$.userName").value("Chat Fan"))
                .andExpect(jsonPath("$.text").value("What a fantastic cover drive!"));

        assertThat(chatLatch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(wsEvents.stream().filter(m -> m.contains("\"type\":\"chat\"")).count()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM chat_messages", Integer.class)).isEqualTo(1);
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(2, TimeUnit.SECONDS);
    }

    @Test
    void enforces5MessagesPer10SecondsSlidingWindowPerUser() throws Exception {
        AuthUser u1 = signup("chat-rl1-" + UUID.randomUUID() + "@example.com", "Spammer");
        AuthUser u2 = signup("chat-rl2-" + UUID.randomUUID() + "@example.com", "Quiet Fan");

        for (int i = 1; i <= 5; i++) {
            mockMvc.perform(post("/api/matches/demo/chat")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"text\":\"Msg %d\"}".formatted(i)))
                    .andExpect(status().isCreated());
        }

        // 6th message within 10s returns 429
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u1.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Msg 6\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429));

        // Second user is unaffected
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u2.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Hello from user 2\"}"))
                .andExpect(status().isCreated());

        // Sliding window resets after 10 seconds (deterministic timestamp check)
        UUID synthetic = UUID.randomUUID();
        long t0 = 1_700_000_000_000L;
        for (int i = 0; i < 5; i++) {
            assertThat(chatRateLimiter.allow(synthetic, t0 + i * 100L)).isTrue();
        }
        assertThat(chatRateLimiter.allow(synthetic, t0 + 9_000L)).isFalse();
        assertThat(chatRateLimiter.allow(synthetic, t0 + 10_001L)).isTrue();
    }

    @Test
    void concurrentRequestsAcrossTwoRateLimiterInstancesAllowExactly5() throws Exception {
        // Two independent ChatRateLimiter instances sharing the exact same Redis
        ChatRateLimiter limiterA = new ChatRateLimiter(redisTemplate);
        ChatRateLimiter limiterB = new ChatRateLimiter(redisTemplate);
        UUID userId = UUID.randomUUID();
        long now = System.currentTimeMillis();

        int threads = 10;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger allowed = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger denied = new java.util.concurrent.atomic.AtomicInteger();
        List<java.util.concurrent.Future<?>> futures = new java.util.ArrayList<>();

        for (int i = 0; i < threads; i++) {
            ChatRateLimiter target = (i % 2 == 0) ? limiterA : limiterB;
            futures.add(pool.submit(() -> {
                try {
                    gate.await();
                    if (target.allow(userId, now)) allowed.incrementAndGet();
                    else denied.incrementAndGet();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        gate.countDown();
        for (var f : futures) f.get();
        pool.shutdown();

        assertThat(allowed.get()).isEqualTo(5);
        assertThat(denied.get()).isEqualTo(5);
    }

    @Test
    void getRecentChatReturnsApprovedMessagesInOrderWithoutEmailsOrBlockedMessages() throws Exception {
        String email = "chat-hist-" + UUID.randomUUID() + "@example.com";
        AuthUser u = signup(email, "History Fan");

        // Post 2 clean messages and 1 blocked message
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"First clean message\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"You are an idiot\"}"))
                .andExpect(status().isUnprocessableEntity());
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + u.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Second clean message\"}"))
                .andExpect(status().isCreated());

        // Public GET without auth header returns only approved messages, oldest-to-newest, no email
        MvcResult getRes = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/matches/demo/chat?limit=50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].text").value("First clean message"))
                .andExpect(jsonPath("$.messages[1].text").value("Second clean message"))
                .andExpect(jsonPath("$.messages[0].userName").value("History Fan"))
                .andExpect(jsonPath("$.messages[0].email").doesNotExist())
                .andReturn();
        assertThat(getRes.getResponse().getContentAsString())
                .doesNotContain(email)
                .doesNotContain("idiot");

        // Respects limit=1 (latest message only)
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/matches/demo/chat?limit=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(1))
                .andExpect(jsonPath("$.messages[0].text").value("Second clean message"));

        // Invalid limit -> 400, unknown match -> 404
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/matches/demo/chat?limit=0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/matches/demo/chat?limit=101"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/matches/missing/chat"))
                .andExpect(status().isNotFound());
    }

    private AuthUser signup(String email, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123!","name":"%s"}
                                """.formatted(email, name)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return new AuthUser(UUID.fromString(root.get("user").get("id").asString()), root.get("token").asString());
    }

    private record AuthUser(UUID id, String token) {
    }
}
