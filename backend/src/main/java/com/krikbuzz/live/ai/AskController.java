package com.krikbuzz.live.ai;

import com.krikbuzz.live.ai.AiDtos.AskRequest;
import com.krikbuzz.live.ai.AiDtos.AskResponse;
import com.krikbuzz.live.ai.AiDtos.CommentaryHistoryResponse;
import com.krikbuzz.live.ai.AiDtos.SummariesResponse;
import com.krikbuzz.live.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{id}")
public class AskController {

    private final AskMatchService askMatchService;
    private final InningsSummaryService inningsSummaryService;
    private final CommentaryService commentaryService;

    public AskController(
            AskMatchService askMatchService,
            InningsSummaryService inningsSummaryService,
            CommentaryService commentaryService
    ) {
        this.askMatchService = askMatchService;
        this.inningsSummaryService = inningsSummaryService;
        this.commentaryService = commentaryService;
    }

    @PostMapping("/ask")
    public AskResponse ask(
            @PathVariable String id,
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody AskRequest request
    ) {
        return askMatchService.ask(id, user, request);
    }

    @GetMapping("/summaries")
    public SummariesResponse summaries(@PathVariable String id) {
        return new SummariesResponse(inningsSummaryService.getCurrentRunSummaries(id));
    }

    @GetMapping("/commentary")
    public CommentaryHistoryResponse commentary(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") long since,
            @RequestParam(defaultValue = "60") int limit
    ) {
        return new CommentaryHistoryResponse(commentaryService.getCommentarySince(id, since, limit));
    }
}
