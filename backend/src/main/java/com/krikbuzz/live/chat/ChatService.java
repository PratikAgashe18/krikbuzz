package com.krikbuzz.live.chat;

import com.krikbuzz.live.auth.AuthenticatedUser;
import com.krikbuzz.live.chat.ChatDtos.ChatMessageDto;
import com.krikbuzz.live.chat.ChatDtos.ChatRequest;
import com.krikbuzz.live.chat.ModerationService.Decision;
import com.krikbuzz.live.match.MatchRepository;
import com.krikbuzz.live.realtime.MatchEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
public class ChatService {

    private final MatchRepository matchRepository;
    private final ChatRateLimiter rateLimiter;
    private final ModerationService moderationService;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final MatchEventPublisher eventPublisher;

    public ChatService(
            MatchRepository matchRepository,
            ChatRateLimiter rateLimiter,
            ModerationService moderationService,
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            MatchEventPublisher eventPublisher
    ) {
        this.matchRepository = matchRepository;
        this.rateLimiter = rateLimiter;
        this.moderationService = moderationService;
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Intentionally NOT @Transactional so the external LLM moderation call never holds
     * a database connection or lock. Only the final INSERT + afterCommit publish runs in a tx.
     */
    public ChatMessageDto postMessage(String matchId, AuthenticatedUser user, ChatRequest request) {
        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        if (request.text() == null || request.text().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message text is required");
        }
        if (!rateLimiter.allow(user.id())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Rate limit exceeded: max 5 chat messages per 10 seconds");
        }

        Decision decision = moderationService.moderate(request.text());
        if (!decision.allowed()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, decision.reason());
        }

        return transactionTemplate.execute(status -> {
            UUID messageId = UUID.randomUUID();
            Instant now = Instant.now();
            jdbcTemplate.update(
                    """
                    INSERT INTO chat_messages (id, match_id, user_id, user_name, text, created_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    messageId, matchId, user.id(), user.name(), request.text(), Timestamp.from(now)
            );

            ChatMessageDto dto = ChatMessageDto.of(messageId, matchId, user.id(), user.name(), request.text(), now);
            eventPublisher.publishAfterCommit(matchId, dto);
            return dto;
        });
    }

    /**
     * Returns recent approved chat messages ordered oldest-to-newest for initial UI load.
     * Blocked messages are never stored, and user emails are never queried or returned.
     */
    public List<ChatMessageDto> getRecentMessages(String matchId, int limit) {
        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        if (limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be between 1 and 100");
        }
        List<ChatMessageDto> rows = new ArrayList<>(jdbcTemplate.query(
                """
                SELECT id, match_id, user_id, user_name, text, created_at
                FROM chat_messages
                WHERE match_id = ?
                ORDER BY created_at DESC, id DESC
                LIMIT ?
                """,
                (rs, rowNum) -> ChatMessageDto.of(
                        rs.getObject("id", UUID.class),
                        rs.getString("match_id"),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("user_name"),
                        rs.getString("text"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                matchId, limit
        ));
        Collections.reverse(rows);
        return rows;
    }
}
