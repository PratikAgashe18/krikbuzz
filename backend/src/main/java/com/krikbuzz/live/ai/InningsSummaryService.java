package com.krikbuzz.live.ai;

import com.krikbuzz.live.ai.AiDtos.InningsSummaryDto;
import com.krikbuzz.live.ai.MatchStatsQueryService.InningsStatsResult;
import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.MatchRepository;
import com.krikbuzz.live.realtime.MatchEventPublisher;
import com.krikbuzz.live.realtime.MatchPresenceService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Generates an innings summary with exactly 3 highlights from computed stats once per
 * (matchId, runId, innings). Runs asynchronously via a bounded queue so ball creation
 * is never delayed.
 */
@Service
@EnableConfigurationProperties({AiProperties.class, LlmProperties.class})
public class InningsSummaryService {

    private static final Logger log = LoggerFactory.getLogger(InningsSummaryService.class);

    private static final String SYSTEM_PROMPT = """
            You are a cricket analyst summarizing a completed innings.
            Given <facts> JSON, write exactly 3 crisp highlight strings (each max 22 words).
            Rules:
            - Use ONLY numbers and player names present in <facts>. Do NOT invent any stats.
            - Output ONLY a raw JSON array of exactly 3 strings, e.g. ["...","...","..."].
            """;

    private record SummaryTask(String matchId, UUID runId, int innings) {
    }

    private final AiProperties aiProperties;
    private final LlmProperties llmProperties;
    private final LlmClient llmClient;
    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final JdbcTemplate jdbcTemplate;
    private final MatchEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final MatchPresenceService presenceService;
    private final LlmBudgetManager budgetManager;

    private final BlockingQueue<SummaryTask> queue;
    private volatile boolean running = false;
    private Thread workerThread;

    public InningsSummaryService(
            AiProperties aiProperties,
            LlmProperties llmProperties,
            LlmClient llmClient,
            MatchRepository matchRepository,
            BallRepository ballRepository,
            JdbcTemplate jdbcTemplate,
            MatchEventPublisher eventPublisher,
            ObjectMapper objectMapper
    ) {
        this(aiProperties, llmProperties, llmClient, matchRepository, ballRepository,
                jdbcTemplate, eventPublisher, objectMapper, null, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public InningsSummaryService(
            AiProperties aiProperties,
            LlmProperties llmProperties,
            LlmClient llmClient,
            MatchRepository matchRepository,
            BallRepository ballRepository,
            JdbcTemplate jdbcTemplate,
            MatchEventPublisher eventPublisher,
            ObjectMapper objectMapper,
            MatchPresenceService presenceService,
            LlmBudgetManager budgetManager
    ) {
        this.aiProperties = aiProperties;
        this.llmProperties = llmProperties;
        this.llmClient = llmClient;
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
        this.presenceService = presenceService;
        this.budgetManager = budgetManager;
        this.queue = new ArrayBlockingQueue<>(aiProperties.summaryQueueCapacity());
    }

    @PostConstruct
    void start() {
        if (!aiProperties.asyncEnabled()) {
            log.info("InningsSummaryService async worker disabled by configuration");
            return;
        }
        running = true;
        workerThread = Thread.ofPlatform().daemon(true).name("krikbuzz-summary-worker").start(this::workerLoop);
    }

    @PreDestroy
    void stop() {
        running = false;
        if (workerThread != null) {
            workerThread.interrupt();
        }
    }

    public void scheduleAfterCommit(String matchId, UUID runId, int innings) {
        SummaryTask task = new SummaryTask(matchId, runId, innings);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enqueue(task);
                }
            });
        } else {
            enqueue(task);
        }
    }

    private void enqueue(SummaryTask task) {
        if (!aiProperties.asyncEnabled()) {
            return;
        }
        if (!queue.offer(task)) {
            log.warn("Innings summary queue full; skipping async enqueue for match={} runId={} innings={}",
                    task.matchId(), task.runId(), task.innings());
        }
    }

    private void workerLoop() {
        while (running) {
            try {
                SummaryTask task = queue.take();
                generateAndStore(task.matchId(), task.runId(), task.innings());
            } catch (InterruptedException ex) {
                if (!running) {
                    Thread.currentThread().interrupt();
                    return;
                }
            } catch (Exception ex) {
                log.warn("Innings summary worker error: {}", ex.getMessage());
            }
        }
    }

    /**
     * Generates and stores the innings summary at most once per (matchId, runId, innings).
     * Never holds a DB transaction during the LLM call.
     */
    public InningsSummaryDto generateAndStore(String matchId, UUID runId, int innings) {
        Integer existing = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM innings_summaries WHERE match_id = ? AND run_id = ? AND innings = ?",
                Integer.class, matchId, runId, innings
        );
        if (existing != null && existing > 0) {
            return findOne(matchId, runId, innings);
        }

        MatchEntity match = matchRepository.findById(matchId).orElse(null);
        if (match == null) {
            return null;
        }
        List<BallEntity> inningsBalls = ballRepository.findByMatchIdAndRunIdAndInningsOrderBySeqAsc(
                matchId, runId, innings);
        if (inningsBalls.isEmpty()) {
            return null;
        }

        InningsStatsResult stats = MatchStatsQueryService.computeInningsSummaryStats(match, innings, inningsBalls);
        List<String> highlights = stats.templateHighlights();
        String source = "TEMPLATE";

        boolean hasViewers = presenceService == null || presenceService.hasActiveViewers(matchId);
        boolean inCooldown = budgetManager != null && budgetManager.isInCooldown();

        if (llmClient.isEnabled() && hasViewers && !inCooldown) {
            try {
                String factsJson = objectMapper.writeValueAsString(stats.facts());
                String raw = llmClient.complete(
                        SYSTEM_PROMPT,
                        "<facts>\n" + factsJson + "\n</facts>",
                        LlmPriority.BACKGROUND,
                        Duration.ofMillis(llmProperties.timeoutMs())
                );
                List<String> candidate = parseAndVerifyHighlights(raw, stats);
                if (candidate != null) {
                    highlights = candidate;
                    source = "LLM";
                } else {
                    log.info("Innings summary LLM output failed verification match={} innings={}; using template",
                            matchId, innings);
                }
            } catch (Exception ex) {
                if (budgetManager != null && ex.getMessage() != null && ex.getMessage().contains("HTTP 429")) {
                    boolean daily = ex.getMessage().contains("PerDay");
                    budgetManager.recordRateLimitCooldown(daily);
                    log.warn("Innings summary pausing background LLM calls for {}s after HTTP 429 (daily={}) match={} innings={}",
                            daily ? 300L : 60L, daily, matchId, innings);
                }
                log.info("Innings summary LLM fallback match={} innings={} reason={}",
                        matchId, innings, ex.getMessage());
            }
        } else if (llmClient.isEnabled()) {
            log.info("Innings summary using template (hasViewers={}, inCooldown={}) match={} innings={}",
                    hasViewers, inCooldown, matchId, innings);
        }

        String highlightsJson = objectMapper.writeValueAsString(highlights);
        Instant now = Instant.now();
        int inserted = jdbcTemplate.update(
                """
                INSERT INTO innings_summaries
                    (id, match_id, run_id, innings, runs, wickets, overs_display, highlights_json, source, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (match_id, run_id, innings) DO NOTHING
                """,
                UUID.randomUUID(), matchId, runId, innings,
                stats.runs(), stats.wickets(), stats.oversDisplay(),
                highlightsJson, source, Timestamp.from(now)
        );

        if (inserted > 0) {
            InningsSummaryDto dto = InningsSummaryDto.of(
                    matchId, runId, innings, stats.runs(), stats.wickets(),
                    stats.oversDisplay(), highlights, source, now);
            eventPublisher.publishAfterCommit(matchId, dto);
            log.info("Innings summary created match={} runId={} innings={} runs={}/{} overs={} source={}",
                    matchId, runId, innings, stats.runs(), stats.wickets(), stats.oversDisplay(), source);
            return dto;
        }
        return findOne(matchId, runId, innings);
    }

    public List<InningsSummaryDto> getCurrentRunSummaries(String matchId) {
        MatchEntity match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));

        return jdbcTemplate.query(
                """
                SELECT match_id, run_id, innings, runs, wickets, overs_display, highlights_json, source, created_at
                FROM innings_summaries
                WHERE match_id = ? AND run_id = ?
                ORDER BY innings ASC
                """,
                (rs, rowNum) -> {
                    List<String> hl = readHighlights(rs.getString("highlights_json"));
                    return InningsSummaryDto.of(
                            rs.getString("match_id"),
                            rs.getObject("run_id", UUID.class),
                            rs.getInt("innings"),
                            rs.getInt("runs"),
                            rs.getInt("wickets"),
                            rs.getString("overs_display"),
                            hl,
                            rs.getString("source"),
                            rs.getTimestamp("created_at").toInstant()
                    );
                },
                match.getId(), match.getCurrentRunId()
        );
    }

    private InningsSummaryDto findOne(String matchId, UUID runId, int innings) {
        List<InningsSummaryDto> list = jdbcTemplate.query(
                """
                SELECT match_id, run_id, innings, runs, wickets, overs_display, highlights_json, source, created_at
                FROM innings_summaries
                WHERE match_id = ? AND run_id = ? AND innings = ?
                """,
                (rs, rowNum) -> InningsSummaryDto.of(
                        rs.getString("match_id"),
                        rs.getObject("run_id", UUID.class),
                        rs.getInt("innings"),
                        rs.getInt("runs"),
                        rs.getInt("wickets"),
                        rs.getString("overs_display"),
                        readHighlights(rs.getString("highlights_json")),
                        rs.getString("source"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                matchId, runId, innings
        );
        return list.isEmpty() ? null : list.get(0);
    }

    private List<String> parseAndVerifyHighlights(String raw, InningsStatsResult stats) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        int start = trimmed.indexOf('[');
        int end = trimmed.lastIndexOf(']');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            List<String> parsed = objectMapper.readValue(
                    trimmed.substring(start, end + 1),
                    new TypeReference<List<String>>() {}
            );
            if (parsed == null || parsed.size() != 3) {
                return null;
            }
            List<String> verified = new ArrayList<>(3);
            for (String item : parsed) {
                String line = CommentaryService.sanitizeLine(item);
                if (line == null || !FactVerifier.verify(
                        line, stats.verifierFacts(), stats.allowedNumbers(), stats.allowedNames(), Set.of())) {
                    return null;
                }
                verified.add(line);
            }
            return verified;
        } catch (Exception ex) {
            return null;
        }
    }

    private List<String> readHighlights(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }
}
