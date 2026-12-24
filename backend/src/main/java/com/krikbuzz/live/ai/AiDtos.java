package com.krikbuzz.live.ai;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AiDtos {

    public static final int MAX_QUESTION_LENGTH = 300;

    private AiDtos() {
    }

    public record AskRequest(
            @NotBlank(message = "Question is required")
            @Size(max = MAX_QUESTION_LENGTH, message = "Question must be at most 300 characters")
            String question
    ) {
        public AskRequest {
            question = question == null ? null : question.trim();
        }
    }

    public record AskResponse(String answer) {
    }

    public record CommentaryEvent(
            String type,
            String matchId,
            long seq,
            String text
    ) {
        public static CommentaryEvent of(String matchId, long seq, String text) {
            return new CommentaryEvent("commentary", matchId, seq, text);
        }
    }

    public record InningsSummaryDto(
            String type,
            String matchId,
            UUID runId,
            int innings,
            int runs,
            int wickets,
            String overs,
            List<String> highlights,
            String source,
            Instant createdAt
    ) {
        public static InningsSummaryDto of(
                String matchId,
                UUID runId,
                int innings,
                int runs,
                int wickets,
                String overs,
                List<String> highlights,
                String source,
                Instant createdAt
        ) {
            return new InningsSummaryDto(
                    "summary", matchId, runId, innings, runs, wickets, overs, highlights, source, createdAt);
        }
    }

    public record SummariesResponse(List<InningsSummaryDto> summaries) {
    }

    public record CommentaryHistoryItem(long seq, String text) {
    }

    public record CommentaryHistoryResponse(List<CommentaryHistoryItem> commentary) {
    }
}
