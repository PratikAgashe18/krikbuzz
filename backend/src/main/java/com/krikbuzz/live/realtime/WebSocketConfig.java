package com.krikbuzz.live.realtime;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.Arrays;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final MatchWebSocketHandler matchWebSocketHandler;
    private final String[] allowedOrigins;

    public WebSocketConfig(
            MatchWebSocketHandler matchWebSocketHandler,
            @Value("${krikbuzz.allowed-origins:http://localhost:3000,http://localhost:8080}") String allowedOriginsCsv
    ) {
        this.matchWebSocketHandler = matchWebSocketHandler;
        this.allowedOrigins = Arrays.stream(allowedOriginsCsv.split(","))
                .map(s -> {
                    String trimmed = s.trim();
                    while (trimmed.endsWith("/")) {
                        trimmed = trimmed.substring(0, trimmed.length() - 1);
                    }
                    return trimmed;
                })
                .filter(s -> !s.isEmpty() && !"*".equals(s))
                .toArray(String[]::new);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // Explicit origins from configuration (never "*").
        // Requests without an Origin header (non-browser test scripts) are permitted by
        // OriginHandshakeInterceptor; browser requests with unknown Origin receive HTTP 403.
        registry.addHandler(matchWebSocketHandler, "/ws")
                .addInterceptors(new OriginHandshakeInterceptor(String.join(",", allowedOrigins)))
                .setAllowedOrigins(allowedOrigins);
    }
}
