package com.krikbuzz.live.chat;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ChatDtos {

    private ChatDtos() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChatRequest(
            @NotBlank(message = "Message text is required")
            @Size(max = 300, message = "Message must not exceed 300 characters")
            String text
    ) {
        public ChatRequest {
            text = text == null ? null : text.trim();
        }
    }

    public record ChatMessageDto(
            String type,
            UUID id,
            String matchId,
            UUID userId,
            String userName,
            String text,
            Instant createdAt
    ) {
        public static ChatMessageDto of(UUID id, String matchId, UUID userId, String userName, String text, Instant createdAt) {
            return new ChatMessageDto("chat", id, matchId, userId, userName, text, createdAt);
        }
    }

    public record ChatHistoryResponse(List<ChatMessageDto> messages) {
    }
}
