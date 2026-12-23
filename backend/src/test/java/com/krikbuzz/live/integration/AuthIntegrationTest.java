package com.krikbuzz.live.integration;

import com.krikbuzz.live.auth.AdminProperties;
import com.krikbuzz.live.auth.AdminSeeder;
import com.krikbuzz.live.auth.JwtService;
import com.krikbuzz.live.auth.Role;
import com.krikbuzz.live.auth.User;
import com.krikbuzz.live.auth.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "krikbuzz.jwt.secret=" + AuthIntegrationTest.JWT_SECRET,
        "krikbuzz.jwt.expiration-seconds=3600",
        "krikbuzz.admin.email=admin@krikbuzz.test",
        "krikbuzz.admin.password=AdminPass123!",
        "krikbuzz.admin.name=Test Admin",
        "krikbuzz.simulator.enabled=false",
        "krikbuzz.realtime.redis-listener-enabled=false",
        "krikbuzz.predictions.recovery-enabled=false",
        "krikbuzz.ai.async-enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AuthIntegrationTest {

    static final String JWT_SECRET = "integration-test-jwt-secret-key-at-least-32-bytes!";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.krikbuzz.live.chat.ChatRateLimiter chatRateLimiter;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.krikbuzz.live.ai.AskRateLimiter askRateLimiter;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AdminSeeder adminSeeder;

    @BeforeEach
    void resetNonAdminUsers() {
        org.mockito.Mockito.when(chatRateLimiter.allow(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        org.mockito.Mockito.when(askRateLimiter.allow(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        jdbcTemplate.update("DELETE FROM innings_summaries");
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM prediction_scores");
        jdbcTemplate.update("DELETE FROM predictions");
        jdbcTemplate.update("DELETE FROM user_scores");
        jdbcTemplate.update("DELETE FROM scored_overs");
        jdbcTemplate.update("DELETE FROM balls");
        jdbcTemplate.update("""
                INSERT INTO match_runs (run_id, match_id, run_number, is_current, started_at, ended_at)
                VALUES ('00000000-0000-0000-0000-000000000001', 'demo', 1, TRUE, NOW(), NULL)
                ON CONFLICT (run_id) DO UPDATE SET is_current = TRUE, ended_at = NULL, run_number = 1
                """);
        jdbcTemplate.update("DELETE FROM match_runs WHERE match_id = 'demo' AND run_id <> '00000000-0000-0000-0000-000000000001'");
        jdbcTemplate.update("""
                UPDATE matches
                SET overs_limit = 20, current_run_id = '00000000-0000-0000-0000-000000000001',
                    run_number = 1, last_seq = 0, innings = 1, current_over = 0, ball_in_over = 0,
                    target_runs = NULL, innings1_runs = 0, innings1_wickets = 0, innings1_balls = 0,
                    innings2_runs = 0, innings2_wickets = 0, innings2_balls = 0
                WHERE id = 'demo'
                """);
        jdbcTemplate.update("DELETE FROM users WHERE LOWER(email) <> 'admin@krikbuzz.test'");
        adminSeeder.seed();
    }

    @Test
    void signupAndLoginSucceedAndNeverLeakPasswordFields() throws Exception {
        MvcResult signupRes = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"  Fan.One@Example.COM ","password":"Password123!","name":"Fan One","role":"ADMIN"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.id").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value("fan.one@example.com"))
                .andExpect(jsonPath("$.user.name").value("Fan One"))
                .andExpect(jsonPath("$.user.role").value("FAN"))
                .andReturn();

        String signupBody = signupRes.getResponse().getContentAsString();
        assertThat(signupBody).doesNotContain("password").doesNotContain("Password123!").doesNotContain("passwordHash");

        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"FAN.ONE@example.com","password":"Password123!"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value("fan.one@example.com"))
                .andExpect(jsonPath("$.user.role").value("FAN"))
                .andReturn();

        assertThat(loginRes.getResponse().getContentAsString())
                .doesNotContain("password").doesNotContain("Password123!").doesNotContain("passwordHash");
    }

    @Test
    void duplicateEmailReturns409RegardlessOfCase() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"dup@example.com","password":"Password123!","name":"First"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"  DUP@Example.COM ","password":"Password456!","name":"Second"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void invalidInputsReturn400WithConsistentErrorShape() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-an-email","password":"Password123!","name":"Fan"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.email").isNotEmpty());

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"short@example.com","password":"short","name":"Fan"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        String over72Bytes = "a".repeat(73);
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"long@example.com","password":"%s","name":"Fan"}
                                """.formatted(over72Bytes)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"noname@example.com","password":"Password123!"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.name").isNotEmpty());
    }

    @Test
    void wrongEmailAndWrongPasswordReturnSame401Message() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"real@example.com","password":"Password123!","name":"Real Fan"}
                                """))
                .andExpect(status().isCreated());

        MvcResult wrongEmail = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"nobody@example.com","password":"Password123!"}
                                """))
                .andExpect(status().isUnauthorized())
                .andReturn();

        MvcResult wrongPass = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"real@example.com","password":"WrongPassword!"}
                                """))
                .andExpect(status().isUnauthorized())
                .andReturn();

        JsonNode err1 = objectMapper.readTree(wrongEmail.getResponse().getContentAsString());
        JsonNode err2 = objectMapper.readTree(wrongPass.getResponse().getContentAsString());
        assertThat(err1.get("message").asString()).isEqualTo(err2.get("message").asString());
    }

    @Test
    void tokenValidationAndRoleBasedAccessRulesAreEnforced() throws Exception {
        // Public routes work without token
        mockMvc.perform(get("/api/health")).andExpect(status().isOk());
        mockMvc.perform(get("/api/matches")).andExpect(status().isOk());

        // Missing, malformed, expired, and tampered tokens all return 401
        mockMvc.perform(post("/api/matches/demo/predictions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized());

        User fanUser = userRepository.saveAndFlush(new User(
                UUID.randomUUID(), "rbac-fan@example.com", passwordEncoder.encode("Password123!"),
                "RBAC Fan", Role.FAN, Instant.now()));
        JwtService expiredIssuer = new JwtService(JWT_SECRET, 60,
                Clock.fixed(Instant.now().minusSeconds(600), ZoneOffset.UTC));
        String expiredToken = expiredIssuer.generateToken(fanUser);

        mockMvc.perform(post("/api/matches/demo/ask")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());

        String fanToken = loginAndGetToken("rbac-fan@example.com", "Password123!");
        String tamperedToken = fanToken.substring(0, fanToken.length() - 2)
                + (fanToken.endsWith("aa") ? "bb" : "aa");
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tamperedToken))
                .andExpect(status().isUnauthorized());

        // FAN passes auth on fan endpoints, gets 403 on simulate, denied on unknown /api route
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"innings":1,"over":1,"bucket":"6-10"}
                                """))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":"Great match!"}
                                """))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/matches/demo/ask")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"question":"What is the score?"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").isNotEmpty());
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(get("/api/unknown"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/unknown")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken))
                .andExpect(status().isForbidden());

        // ADMIN passes security check on simulate (real SimulatorController returns newly created ball)
        String adminToken = loginAndGetToken("admin@krikbuzz.test", "AdminPass123!");
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("ball"))
                .andExpect(jsonPath("$.seq").isNumber());
    }

    @Test
    void adminSeedingIsIdempotentAndConcurrentSafeAndNeverPromotesFan() throws Exception {
        // Seed twice sequentially and concurrently
        adminSeeder.seed();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        Future<?> f1 = pool.submit(() -> {
            await(gate);
            adminSeeder.seed();
        });
        Future<?> f2 = pool.submit(() -> {
            await(gate);
            adminSeeder.seed();
        });
        gate.countDown();
        f1.get();
        f2.get();
        pool.shutdown();

        Integer adminCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE LOWER(email) = 'admin@krikbuzz.test'", Integer.class);
        assertThat(adminCount).isEqualTo(1);

        // Existing FAN with same email must NOT be promoted
        userRepository.saveAndFlush(new User(
                UUID.randomUUID(), "existing-fan@example.com", passwordEncoder.encode("Password123!"),
                "Existing Fan", Role.FAN, Instant.now()));
        AdminSeeder conflictSeeder = new AdminSeeder(
                new AdminProperties("Existing-Fan@Example.com", "AdminPass123!", "Would Be Admin"),
                userRepository, passwordEncoder, jdbcTemplate);
        conflictSeeder.seed();

        User reloaded = userRepository.findByEmailIgnoreCase("existing-fan@example.com").orElseThrow();
        assertThat(reloaded.getRole()).isEqualTo(Role.FAN);
    }

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asString();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
