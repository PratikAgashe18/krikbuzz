package com.krikbuzz.live.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Receives Redis Pub/Sub events and delegates asynchronously to {@link RealtimeHub}
 * so the Redis listener thread is never stalled by slow clients or DB gap fills.
 */
@Component
public class MatchEventSubscriber implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(MatchEventSubscriber.class);

    private final RealtimeHub realtimeHub;

    public MatchEventSubscriber(RealtimeHub realtimeHub) {
        this.realtimeHub = realtimeHub;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
            if (!channel.startsWith(MatchEventPublisher.CHANNEL_PREFIX)) {
                return;
            }
            String matchId = channel.substring(MatchEventPublisher.CHANNEL_PREFIX.length());
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            realtimeHub.onIncomingEvent(matchId, json);
        } catch (Exception ex) {
            log.warn("Failed to process Redis realtime message: {}", ex.getMessage());
        }
    }
}
