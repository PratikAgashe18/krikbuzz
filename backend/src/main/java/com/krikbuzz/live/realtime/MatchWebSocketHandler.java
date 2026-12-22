package com.krikbuzz.live.realtime;

import com.krikbuzz.live.match.MatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

/**
 * Raw read-only WebSocket endpoint: {@code WS /ws?matchId=<id>&since=<seq>}.
 * No STOMP or SockJS. Client messages are ignored.
 */
@Component
public class MatchWebSocketHandler extends TextWebSocketHandler {

    public static final CloseStatus CLOSE_INVALID_PARAM = new CloseStatus(4003, "Invalid matchId or since parameter");
    public static final CloseStatus CLOSE_MATCH_NOT_FOUND = new CloseStatus(4004, "Match not found");

    private static final String ATTR_MATCH_ID = "krikbuzz.matchId";
    private static final Logger log = LoggerFactory.getLogger(MatchWebSocketHandler.class);

    private final MatchRepository matchRepository;
    private final RealtimeHub realtimeHub;

    public MatchWebSocketHandler(MatchRepository matchRepository, RealtimeHub realtimeHub) {
        this.matchRepository = matchRepository;
        this.realtimeHub = realtimeHub;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        URI uri = session.getUri();
        if (uri == null) {
            session.close(CLOSE_INVALID_PARAM);
            return;
        }
        var params = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        String matchId = params.getFirst("matchId");
        if (matchId == null || matchId.isBlank()) {
            session.close(CLOSE_INVALID_PARAM);
            return;
        }

        Long since = null;
        String sinceParam = params.getFirst("since");
        if (sinceParam != null) {
            try {
                since = Long.parseLong(sinceParam.trim());
                if (since < 0) {
                    session.close(CLOSE_INVALID_PARAM);
                    return;
                }
            } catch (NumberFormatException ex) {
                session.close(CLOSE_INVALID_PARAM);
                return;
            }
        }

        if (!matchRepository.existsById(matchId)) {
            session.close(CLOSE_MATCH_NOT_FOUND);
            return;
        }

        session.getAttributes().put(ATTR_MATCH_ID, matchId);
        realtimeHub.register(matchId, session, since);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // Read-only stream: ignore client messages.
        log.debug("Ignoring inbound WS text message from session {}", session.getId());
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        // Read-only stream: ignore binary messages.
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Object matchId = session.getAttributes().get(ATTR_MATCH_ID);
        if (matchId instanceof String id) {
            realtimeHub.unregister(id, session.getId());
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        Object matchId = session.getAttributes().get(ATTR_MATCH_ID);
        if (matchId instanceof String id) {
            realtimeHub.unregister(id, session.getId());
        }
    }
}
