package com.krikbuzz.live.unit;

import com.krikbuzz.live.auth.JwtAuthFilter;
import com.krikbuzz.live.auth.JwtService;
import com.krikbuzz.live.auth.RestAuthHandlers;
import com.krikbuzz.live.auth.SecurityConfig;
import com.krikbuzz.live.common.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, RestAuthHandlers.class, JwtAuthFilter.class, JwtService.class})
@TestPropertySource(properties = "krikbuzz.jwt.secret=test-only-jwt-signing-key-that-exceeds-32-bytes")
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthReturnsOk() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }
}
