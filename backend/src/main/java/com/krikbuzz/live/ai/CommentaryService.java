package com.krikbuzz.live.ai;

import com.krikbuzz.live.ai.AiDtos.CommentaryEvent;
import com.krikbuzz.live.match.MatchDtos.BallDto;
import com.krikbuzz.live.realtime.MatchEventPublisher;
import com.krikbuzz.live.realtime.MatchPresenceService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Generates one concise commentary line per ball asynchronously using a bounded queue,
 * strictly from that ball's data only. Never delays ball creation or WebSocket ball delivery.
 */
@Service
@EnableConfigurationProperties({AiProperties.class, LlmProperties.class})
public class CommentaryService {

    private static final Logger log = LoggerFactory.getLogger(CommentaryService.class);
    private static final int MAX_COMMENTARY_LENGTH = 220;

    private static final String SYSTEM_PROMPT = """
            You are a live cricket commentator. Write exactly ONE short, energetic sentence (max 18 words)
            describing ONLY the single delivery provided in the JSON data.
            Rules:
            - Mention the batter's name.
            - Use ONLY numbers present in the delivery data. Do NOT invent match totals, strike rates,
              milestones, partnerships, or historical facts.
            - Do NOT mention any player other than the batter, bowler, or non-striker listed.
            - Output plain text only, with no quotes, markdown, or emojis.
            """;

    private final AiProperties aiProperties;
    private final LlmProperties llmProperties;
    private final LlmClient llmClient;
    private final JdbcTemplate jdbcTemplate;
    private final MatchEventPublisher eventPublisher;
    private final MatchPresenceService presenceService;
    private final LlmBudgetManager budgetManager;

    private final BlockingQueue<BallDto> queue;
    private final Semaphore overflowTemplateSlots = new Semaphore(4);

    private final AtomicLong modelCount = new AtomicLong(0);
    private final AtomicLong templateCount = new AtomicLong(0);
    private final AtomicLong templateNoViewersCount = new AtomicLong(0);
    private final AtomicLong templateBudgetCount = new AtomicLong(0);
    private final AtomicLong templateVerifyCount = new AtomicLong(0);
    private final AtomicLong templateErrorCount = new AtomicLong(0);

    private volatile boolean running = false;
    private volatile long localCooldownUntilMs = 0L;
    private Thread workerThread;

    public record CommentaryStats(
            long modelCount,
            long templateCount,
            long templateNoViewersCount,
            long templateBudgetCount,
            long templateVerifyCount,
            long templateErrorCount,
            int queueSize
    ) {
    }

    public CommentaryService(
            AiProperties aiProperties,
            LlmProperties llmProperties,
            LlmClient llmClient,
            JdbcTemplate jdbcTemplate,
            MatchEventPublisher eventPublisher
    ) {
        this(aiProperties, llmProperties, llmClient, jdbcTemplate, eventPublisher, null, null);
    }

    public CommentaryService(
            AiProperties aiProperties,
            LlmProperties llmProperties,
            LlmClient llmClient,
            JdbcTemplate jdbcTemplate,
            MatchEventPublisher eventPublisher,
            MatchPresenceService presenceService
    ) {
        this(aiProperties, llmProperties, llmClient, jdbcTemplate, eventPublisher, presenceService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public CommentaryService(
            AiProperties aiProperties,
            LlmProperties llmProperties,
            LlmClient llmClient,
            JdbcTemplate jdbcTemplate,
            MatchEventPublisher eventPublisher,
            MatchPresenceService presenceService,
            LlmBudgetManager budgetManager
    ) {
        this.aiProperties = aiProperties;
        this.llmProperties = llmProperties;
        this.llmClient = llmClient;
        this.jdbcTemplate = jdbcTemplate;
        this.eventPublisher = eventPublisher;
        this.presenceService = presenceService;
        this.budgetManager = budgetManager;
        this.queue = new ArrayBlockingQueue<>(aiProperties.commentaryQueueCapacity());
    }

    @PostConstruct
    void start() {
        if (!aiProperties.asyncEnabled()) {
            log.info("CommentaryService async worker disabled by configuration");
            return;
        }
        running = true;
        workerThread = Thread.ofPlatform().daemon(true).name("krikbuzz-commentary-worker").start(this::workerLoop);
        log.info("CommentaryService started (queueCapacity={})", aiProperties.commentaryQueueCapacity());
    }

    @PreDestroy
    void stop() {
        running = false;
        if (workerThread != null) {
            workerThread.interrupt();
        }
    }

    /**
     * Schedules async commentary generation strictly after the ball transaction commits.
     * Non-blocking: never slows down ball creation even if the LLM is slow or down.
     */
    public void scheduleAfterCommit(BallDto ball) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enqueue(ball);
                }
            });
        } else {
            enqueue(ball);
        }
    }

    private void enqueue(BallDto ball) {
        if (!aiProperties.asyncEnabled()) {
            return;
        }
        if (!queue.offer(ball)) {
            log.warn("Commentary queue full (capacity={}); using template fallback for match={} seq={}",
                    aiProperties.commentaryQueueCapacity(), ball.matchId(), ball.seq());
            templateBudgetCount.incrementAndGet();
            if (overflowTemplateSlots.tryAcquire()) {
                Thread.ofVirtual().name("commentary-overflow-" + ball.seq()).start(() -> {
                    try {
                        saveAndPublishIfMissing(ball, buildTemplate(ball), "TEMPLATE", 0L);
                    } finally {
                        overflowTemplateSlots.release();
                    }
                });
            }
        }
    }

    private void workerLoop() {
        while (running) {
            try {
                BallDto ball = queue.take();
                generateAndStore(ball);
            } catch (InterruptedException ex) {
                if (!running) {
                    Thread.currentThread().interrupt();
                    return;
                }
            } catch (Exception ex) {
                log.warn("Commentary worker error: {}", ex.getMessage());
            }
        }
    }

    /**
     * Generates (at most once per ball), verifies, persists, and broadcasts commentary.
     * Safe to call directly in tests. Never holds a DB transaction during the LLM call.
     */
    public String generateAndStore(BallDto ball) {
        List<String> existing = jdbcTemplate.query(
                "SELECT commentary FROM balls WHERE match_id = ? AND seq = ?",
                (rs, rowNum) -> rs.getString(1),
                ball.matchId(), ball.seq()
        );
        if (existing.isEmpty()) {
            // Ball was pruned or does not exist.
            return null;
        }
        if (existing.get(0) != null) {
            // Already generated once for this ball.
            return existing.get(0);
        }

        long startMs = System.currentTimeMillis();
        String text;
        String source = "TEMPLATE";

        if (!llmClient.isEnabled()) {
            text = buildTemplate(ball);
        } else if (presenceService != null && !presenceService.hasActiveViewers(ball.matchId())) {
            templateNoViewersCount.incrementAndGet();
            text = buildTemplate(ball);
        } else if (isInCooldown()) {
            templateBudgetCount.incrementAndGet();
            text = buildTemplate(ball);
        } else {
            String userPrompt = buildBallPrompt(ball);
            try {
                String raw = llmClient.complete(
                        SYSTEM_PROMPT,
                        userPrompt,
                        LlmPriority.BACKGROUND,
                        Duration.ofMillis(llmProperties.timeoutMs())
                );
                String candidate = sanitizeLine(raw);
                Set<String> allowedNums = MatchStatsQueryService.ballAllowedNumbers(ball);
                Set<String> allowedNames = Set.of(ball.batter(), ball.bowler(), ball.nonStriker());
                Set<String> requiredNames = Set.of(ball.batter());

                if (candidate != null && FactVerifier.verify(
                        candidate, MatchStatsQueryService.ballFacts(ball),
                        allowedNums, allowedNames, requiredNames)) {
                    text = candidate;
                    source = "LLM";
                } else {
                    templateVerifyCount.incrementAndGet();
                    log.info("Commentary LLM output failed verification match={} seq={}; using template",
                            ball.matchId(), ball.seq());
                    text = buildTemplate(ball);
                }
            } catch (LlmException ex) {
                if (ex.getReason() == LlmException.Reason.BUDGET_EXHAUSTED) {
                    templateBudgetCount.incrementAndGet();
                } else {
                    templateErrorCount.incrementAndGet();
                    if (ex.getMessage() != null && ex.getMessage().contains("HTTP 429")) {
                        boolean daily = ex.getMessage().contains("PerDay");
                        recordCooldown(daily);
                        log.warn("Commentary pausing background LLM calls for {}s after HTTP 429 (daily={}) match={} seq={}",
                                daily ? 300L : 60L, daily, ball.matchId(), ball.seq());
                    }
                }
                log.info("Commentary LLM fallback match={} seq={} reason={} detail={}",
                        ball.matchId(), ball.seq(), ex.getReason(), ex.getMessage());
                text = buildTemplate(ball);
            } catch (Exception ex) {
                templateErrorCount.incrementAndGet();
                log.warn("Commentary LLM unexpected error match={} seq={}: {}",
                        ball.matchId(), ball.seq(), ex.getMessage());
                text = buildTemplate(ball);
            }
        }

        long latencyMs = System.currentTimeMillis() - startMs;
        saveAndPublishIfMissing(ball, text, source, latencyMs);
        return text;
    }

    private void saveAndPublishIfMissing(BallDto ball, String text, String source, long latencyMs) {
        int updated = jdbcTemplate.update(
                "UPDATE balls SET commentary = ? WHERE match_id = ? AND seq = ? AND commentary IS NULL",
                text, ball.matchId(), ball.seq()
        );
        if (updated > 0) {
            if ("LLM".equals(source)) {
                modelCount.incrementAndGet();
            } else {
                templateCount.incrementAndGet();
            }
            CommentaryEvent event = CommentaryEvent.of(ball.matchId(), ball.seq(), text);
            eventPublisher.publishAfterCommit(ball.matchId(), event);
            log.info("Commentary generated match={} seq={} source={} latencyMs={} totals[model={},template={},noViewers={},budget={},verify={},error={}]",
                    ball.matchId(), ball.seq(), source, latencyMs,
                    modelCount.get(), templateCount.get(), templateNoViewersCount.get(),
                    templateBudgetCount.get(), templateVerifyCount.get(), templateErrorCount.get());
        }
    }

    private boolean isInCooldown() {
        return budgetManager != null
                ? budgetManager.isInCooldown()
                : System.currentTimeMillis() < localCooldownUntilMs;
    }

    private void recordCooldown(boolean daily) {
        if (budgetManager != null) {
            budgetManager.recordRateLimitCooldown(daily);
        } else {
            localCooldownUntilMs = System.currentTimeMillis() + (daily ? 300_000L : 60_000L);
        }
    }

    public CommentaryStats getStats() {
        return new CommentaryStats(
                modelCount.get(),
                templateCount.get(),
                templateNoViewersCount.get(),
                templateBudgetCount.get(),
                templateVerifyCount.get(),
                templateErrorCount.get(),
                queue.size()
        );
    }

    /**
     * Returns stored per-ball commentary lines with seq > since (up to the latest limit rows),
     * ordered ascending by seq so page refreshes restore commentary without changing /balls.
     */
    public List<AiDtos.CommentaryHistoryItem> getCommentarySince(String matchId, long since, int limit) {
        if (since < 0) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "since must be >= 0");
        }
        if (limit < 1 || limit > 200) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "limit must be between 1 and 200");
        }
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM matches WHERE id = ?", Integer.class, matchId);
        if (exists == null || exists == 0) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        List<AiDtos.CommentaryHistoryItem> rows = new ArrayList<>(jdbcTemplate.query(
                """
                SELECT seq, commentary
                FROM balls
                WHERE match_id = ? AND seq > ? AND commentary IS NOT NULL
                ORDER BY seq DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new AiDtos.CommentaryHistoryItem(
                        rs.getLong("seq"),
                        rs.getString("commentary")
                ),
                matchId, since, limit
        ));
        Collections.reverse(rows);
        return rows;
    }

    private String buildBallPrompt(BallDto b) {
        return """
                <ball>
                {"innings":%d,"over":%d,"ballInOver":%d,"batter":"%s","bowler":"%s","nonStriker":"%s","runsBat":%d,"extras":%d,"extraType":"%s","wicket":%s,"isLegal":%s}
                </ball>
                """.formatted(
                b.innings(), b.over(), b.ballInOver(),
                escape(b.batter()), escape(b.bowler()), escape(b.nonStriker()),
                b.runsBat(), b.extras(), b.extraType(), b.wicket(), b.isLegal()
        );
    }

    static String buildTemplate(BallDto b) {
        String prefix = b.over() + "." + b.ballInOver() + " ";
        if (b.wicket()) {
            return prefix + b.bowler() + " strikes! WICKET — " + b.batter() + " has to depart.";
        }
        String extra = b.extraType();
        if ("WIDE".equals(extra)) {
            int total = b.runsBat() + b.extras();
            return prefix + b.bowler() + " sprays it down the leg side, wide called against " + b.batter()
                    + " (" + total + (total == 1 ? " extra" : " extras") + ").";
        }
        if ("NO_BALL".equals(extra)) {
            int total = b.runsBat() + b.extras();
            return prefix + "No-ball from " + b.bowler() + " to " + b.batter()
                    + " — " + total + " total " + (total == 1 ? "run" : "runs") + " off the delivery.";
        }
        if ("BYE".equals(extra)) {
            return prefix + b.bowler() + " beats " + b.batter() + ", " + b.extras()
                    + (b.extras() == 1 ? " bye" : " byes") + " taken.";
        }
        if ("LEG_BYE".equals(extra)) {
            return prefix + b.bowler() + " hits the pads of " + b.batter() + ", " + b.extras()
                    + (b.extras() == 1 ? " leg bye." : " leg byes.");
        }
        return switch (b.runsBat()) {
            case 0 -> prefix + b.bowler() + " keeps it tight to " + b.batter() + ", dot ball.";
            case 1 -> prefix + b.batter() + " works " + b.bowler() + " away for a single.";
            case 2 -> prefix + b.batter() + " drives " + b.bowler() + " into the gap for 2 runs.";
            case 3 -> prefix + b.batter() + " pushes " + b.bowler() + " wide and runs 3.";
            case 4 -> prefix + "FOUR! " + b.batter() + " cracks " + b.bowler() + " to the boundary.";
            case 6 -> prefix + "SIX! " + b.batter() + " launches " + b.bowler() + " way over the rope!";
            default -> prefix + b.batter() + " takes " + b.runsBat() + " runs off " + b.bowler() + ".";
        };
    }

    static String sanitizeLine(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replace('\r', ' ')
                .replace('\n', ' ')
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.startsWith("\"") && cleaned.endsWith("\"") && cleaned.length() >= 2) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
        }
        if (cleaned.isBlank() || cleaned.length() > MAX_COMMENTARY_LENGTH) {
            return null;
        }
        return cleaned;
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\"", "'");
    }
}
