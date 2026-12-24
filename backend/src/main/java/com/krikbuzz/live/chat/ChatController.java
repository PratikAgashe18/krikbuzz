package com.krikbuzz.live.chat;

import com.krikbuzz.live.auth.AuthenticatedUser;
import com.krikbuzz.live.chat.ChatDtos.ChatHistoryResponse;
import com.krikbuzz.live.chat.ChatDtos.ChatMessageDto;
import com.krikbuzz.live.chat.ChatDtos.ChatRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping("/{id}/chat")
    public ChatHistoryResponse getRecentMessages(
            @PathVariable String id,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return new ChatHistoryResponse(chatService.getRecentMessages(id, limit));
    }

    @PostMapping("/{id}/chat")
    public ResponseEntity<ChatMessageDto> postMessage(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody ChatRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(chatService.postMessage(id, user, request));
    }
}
