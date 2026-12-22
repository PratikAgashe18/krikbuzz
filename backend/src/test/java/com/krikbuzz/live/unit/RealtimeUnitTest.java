package com.krikbuzz.live.unit;

import com.krikbuzz.live.realtime.ClientSession;
import com.krikbuzz.live.realtime.MatchEventPublisher;
import com.krikbuzz.live.realtime.OriginHandshakeInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RealtimeUnitTest {

    @Test
    void originInterceptorAllowsConfiguredAndMissingOriginAndRejectsUnknown() {
        var interceptor = new OriginHandshakeInterceptor("http://localhost:3000/, https://app.example.com");

        assertThat(checkOrigin(interceptor, null)).isEqualTo(HttpStatus.OK);
        assertThat(checkOrigin(interceptor, "http://localhost:3000")).isEqualTo(HttpStatus.OK);
        assertThat(checkOrigin(interceptor, "https://app.example.com/")).isEqualTo(HttpStatus.OK);
        assertThat(checkOrigin(interceptor, "https://evil.example.com")).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void clientSessionDeduplicatesDuringReplayAndPassesOtherEventTypes() {
        FakeWebSocketSession raw = new FakeWebSocketSession("s1", 0);
        ClientSession session = new ClientSession(raw, "demo", 5L, 2000, 131_072, Runnable::run, () -> {});

        // Live balls & chat arrive while DB replay is running
        session.deliverLive("ball", 7L, "{\"type\":\"ball\",\"seq\":7}");
        session.deliverLive("ball", 8L, "{\"type\":\"ball\",\"seq\":8}");
        session.deliverLive("commentary", 7L, "{\"type\":\"commentary\",\"seq\":7,\"text\":\"Four!\"}");
        session.deliverLive("ball", 9L, "{\"type\":\"ball\",\"seq\":9}");

        // DB replay sends 6, 7, 8
        assertThat(session.sendReplayBall(6L, "{\"type\":\"ball\",\"seq\":6}")).isTrue();
        assertThat(session.sendReplayBall(7L, "{\"type\":\"ball\",\"seq\":7}")).isTrue();
        assertThat(session.sendReplayBall(8L, "{\"type\":\"ball\",\"seq\":8}")).isTrue();

        // Flush buffer: duplicates 7,8 skipped; commentary and ball 9 sent!
        assertThat(session.finishReplayOrContinue()).isTrue();

        assertThat(raw.sentMessages).containsExactly(
                "{\"type\":\"ball\",\"seq\":6}",
                "{\"type\":\"ball\",\"seq\":7}",
                "{\"type\":\"ball\",\"seq\":8}",
                "{\"type\":\"commentary\",\"seq\":7,\"text\":\"Four!\"}",
                "{\"type\":\"ball\",\"seq\":9}"
        );
    }

    @Test
    void slowClientIsDroppedWhileHealthyClientKeepsReceiving() throws Exception {
        CountDownLatch slowStarted = new CountDownLatch(1);
        AtomicBoolean slowEvicted = new AtomicBoolean(false);
        FakeWebSocketSession slowRaw = new FakeWebSocketSession("slow", 400) {
            @Override
            public void sendMessage(WebSocketMessage<?> message) throws IOException {
                slowStarted.countDown();
                try {
                    Thread.sleep(600);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        FakeWebSocketSession fastRaw = new FakeWebSocketSession("fast", 0);

        var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        ClientSession slowSession = new ClientSession(slowRaw, "demo", null, 150, 200, executor, () -> slowEvicted.set(true));
        ClientSession fastSession = new ClientSession(fastRaw, "demo", null, 2000, 64_000, Runnable::run, () -> {});

        String payload = "{\"type\":\"ball\",\"seq\":1,\"padding\":\"" + "x".repeat(80) + "\"}";
        slowSession.deliverLive("ball", 1L, payload);
        slowStarted.await(1, TimeUnit.SECONDS);

        // Wait past sendTimeLimitMs (150ms) so in-flight slow write triggers eviction on next delivery
        Thread.sleep(200);
        slowSession.deliverLive("ball", 2L, payload);
        fastSession.deliverLive("ball", 1L, "{\"type\":\"ball\",\"seq\":1}");
        fastSession.deliverLive("ball", 2L, "{\"type\":\"ball\",\"seq\":2}");
        Thread.sleep(200);
        executor.shutdownNow();

        assertThat(slowEvicted.get() || !slowSession.isOpen()).isTrue();
        assertThat(fastRaw.sentMessages).hasSize(2);
    }

    @Test
    void redisPublishFailureDoesNotThrow() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.convertAndSend(anyString(), anyString())).thenThrow(new RuntimeException("Redis down"));
        MatchEventPublisher publisher = new MatchEventPublisher(redis, new ObjectMapper());

        assertThatCode(() -> publisher.publishRawAfterCommit("demo", "{\"type\":\"ball\",\"seq\":1}"))
                .doesNotThrowAnyException();
    }

    private HttpStatus checkOrigin(OriginHandshakeInterceptor interceptor, String origin) {
        ServerHttpRequest req = mock(ServerHttpRequest.class);
        ServerHttpResponse res = mock(ServerHttpResponse.class);
        HttpHeaders headers = new HttpHeaders();
        if (origin != null) {
            headers.setOrigin(origin);
        }
        when(req.getHeaders()).thenReturn(headers);
        final HttpStatus[] captured = {HttpStatus.OK};
        org.mockito.Mockito.doAnswer(inv -> {
            captured[0] = inv.getArgument(0);
            return null;
        }).when(res).setStatusCode(org.mockito.ArgumentMatchers.any());
        boolean allowed = interceptor.beforeHandshake(req, res, null, new HashMap<>());
        return allowed ? HttpStatus.OK : captured[0];
    }

    private static class FakeWebSocketSession implements WebSocketSession {
        private final String id;
        private final int delayMs;
        private final AtomicBoolean open = new AtomicBoolean(true);
        final List<String> sentMessages = Collections.synchronizedList(new ArrayList<>());

        FakeWebSocketSession(String id, int delayMs) {
            this.id = id;
            this.delayMs = delayMs;
        }

        @Override public String getId() { return id; }
        @Override public URI getUri() { return URI.create("ws://localhost/ws?matchId=demo"); }
        @Override public HttpHeaders getHandshakeHeaders() { return new HttpHeaders(); }
        @Override public Map<String, Object> getAttributes() { return new HashMap<>(); }
        @Override public Principal getPrincipal() { return null; }
        @Override public InetSocketAddress getLocalAddress() { return null; }
        @Override public InetSocketAddress getRemoteAddress() { return null; }
        @Override public String getAcceptedProtocol() { return null; }
        @Override public void setTextMessageSizeLimit(int messageSizeLimit) {}
        @Override public int getTextMessageSizeLimit() { return 65536; }
        @Override public void setBinaryMessageSizeLimit(int messageSizeLimit) {}
        @Override public int getBinaryMessageSizeLimit() { return 65536; }
        @Override public List<WebSocketExtension> getExtensions() { return List.of(); }
        @Override public boolean isOpen() { return open.get(); }
        @Override public void close() { open.set(false); }
        @Override public void close(CloseStatus status) { open.set(false); }
        @Override
        public void sendMessage(WebSocketMessage<?> message) throws IOException {
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            if (message instanceof TextMessage text) {
                sentMessages.add(text.getPayload());
            }
        }
    }
}
