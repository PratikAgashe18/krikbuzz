package com.krikbuzz.live.realtime;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Enforces configured ALLOWED_ORIGINS on browser WebSocket handshakes without using "*".
 * <p>
 * Requests WITHOUT an {@code Origin} header (non-browser clients such as automated contract
 * and load-test scripts) are allowed, since browsers always send {@code Origin} on WebSocket
 * upgrades. Requests with an unrecognized {@code Origin} are rejected with HTTP 403.
 */
@Component
public class OriginHandshakeInterceptor implements HandshakeInterceptor {

    private final Set<String> allowedOrigins;

    public OriginHandshakeInterceptor(
            @Value("${krikbuzz.allowed-origins:http://localhost:3000,http://localhost:8080}") String allowedOriginsCsv
    ) {
        this.allowedOrigins = Arrays.stream(allowedOriginsCsv.split(","))
                .map(OriginHandshakeInterceptor::normalizeOrigin)
                .filter(s -> !s.isEmpty() && !"*".equals(s))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes
    ) {
        String origin = request.getHeaders().getOrigin();
        if (origin == null || origin.isBlank()) {
            return true;
        }
        if (allowedOrigins.contains(normalizeOrigin(origin))) {
            return true;
        }
        response.setStatusCode(HttpStatus.FORBIDDEN);
        return false;
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception
    ) {
    }

    private static String normalizeOrigin(String origin) {
        String trimmed = origin.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.toLowerCase();
    }
}
