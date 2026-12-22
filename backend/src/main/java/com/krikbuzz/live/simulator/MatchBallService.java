package com.krikbuzz.live.simulator;

import com.krikbuzz.live.ai.CommentaryService;
import com.krikbuzz.live.ai.InningsSummaryService;
import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.match.MatchDtos.BallDto;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.MatchRepository;
import com.krikbuzz.live.match.MatchRunEntity;
import com.krikbuzz.live.match.MatchRunRepository;
import com.krikbuzz.live.match.MatchStatus;
import com.krikbuzz.live.match.RunRetentionService;
import com.krikbuzz.live.prediction.PredictionScoringService;
import com.krikbuzz.live.realtime.MatchEventPublisher;
import com.krikbuzz.live.simulator.CricketEngine.BallInput;
import com.krikbuzz.live.simulator.CricketEngine.GeneratedBall;
import com.krikbuzz.live.simulator.CricketEngine.State;
import com.krikbuzz.live.simulator.CricketEngine.StepResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Serializes all ball creation using SELECT ... FOR UPDATE on the matches row so that
 * leader simulation ticks and manual ADMIN /simulate requests on any instance never
 * produce duplicate or skipped seq values.
 */
@Service
@EnableConfigurationProperties(SimulatorProperties.class)
public class MatchBallService {

    private static final Logger log = LoggerFactory.getLogger(MatchBallService.class);

    private final MatchRepository matchRepository;
    private final MatchRunRepository matchRunRepository;
    private final BallRepository ballRepository;
    private final RunRetentionService runRetentionService;
    private final MatchEventPublisher eventPublisher;
    private final PredictionScoringService predictionScoringService;
    private final CommentaryService commentaryService;
    private final InningsSummaryService inningsSummaryService;
    private final SimulatorProperties properties;
    private final RandomGenerator random = new Random();

    public MatchBallService(
            MatchRepository matchRepository,
            MatchRunRepository matchRunRepository,
            BallRepository ballRepository,
            RunRetentionService runRetentionService,
            MatchEventPublisher eventPublisher,
            PredictionScoringService predictionScoringService,
            CommentaryService commentaryService,
            InningsSummaryService inningsSummaryService,
            SimulatorProperties properties
    ) {
        this.matchRepository = matchRepository;
        this.matchRunRepository = matchRunRepository;
        this.ballRepository = ballRepository;
        this.runRetentionService = runRetentionService;
        this.eventPublisher = eventPublisher;
        this.predictionScoringService = predictionScoringService;
        this.commentaryService = commentaryService;
        this.inningsSummaryService = inningsSummaryService;
        this.properties = properties;
    }

    @Transactional
    public BallDto advanceOneBall(String matchId) {
        return advanceOneBall(matchId, this.random);
    }

    @Transactional
    public BallDto advanceOneBall(String matchId, RandomGenerator rng) {
        long tStartNs = System.nanoTime();
        MatchEntity match = matchRepository.findByIdForUpdate(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found: " + matchId));
        long tLockNs = System.nanoTime();

        List<BallEntity> currentRunBalls = ballRepository.findByMatchIdAndRunIdOrderBySeqAsc(
                match.getId(), match.getCurrentRunId());
        List<BallInput> inputs = currentRunBalls.stream()
                .map(b -> new BallInput(
                        b.getInnings(), b.getOverNum(), b.getBallInOver(),
                        b.getBatter(), b.getBowler(), b.getNonStriker(),
                        b.getRunsBat(), b.getExtras(), b.getExtraType(),
                        b.isWicket(), b.getDismissedBatter(), b.isLegal()
                ))
                .toList();

        State state = CricketEngine.reconstructState(match.getOversLimit(), inputs);
        Instant now = Instant.now();
        if (state.matchEnded()) {
            state = startNewRun(match, now);
            if (match.isDemo()) {
                runRetentionService.pruneOldRuns(match.getId(), properties.retainDemoRuns());
            }
        }
        long tLoadNs = System.nanoTime();

        StepResult step = CricketEngine.nextDelivery(state, rng);
        GeneratedBall generated = step.ball();
        State next = step.nextState();

        long nextSeq = match.getLastSeq() + 1;
        now = Instant.now();
        BallEntity ballEntity = new BallEntity(
                UUID.randomUUID(),
                match.getId(),
                match.getCurrentRunId(),
                nextSeq,
                generated.innings(),
                generated.over(),
                generated.ballInOver(),
                generated.batter(),
                generated.bowler(),
                generated.nonStriker(),
                generated.runsBat(),
                generated.extras(),
                generated.extraType(),
                generated.wicket(),
                generated.wicketType(),
                generated.dismissedBatter(),
                generated.isLegal(),
                now
        );
        ballRepository.saveAndFlush(ballEntity);

        match.setLastSeq(nextSeq);
        match.setStatus(MatchStatus.LIVE);
        match.setInnings(next.innings());
        match.setCurrentOver(generated.over());
        match.setBallInOver(generated.ballInOver());
        match.setTargetRuns(next.targetRuns());
        match.setInnings1Runs(next.innings1Runs());
        match.setInnings1Wickets(next.innings1Wickets());
        match.setInnings1Balls(next.innings1Balls());
        match.setInnings2Runs(next.innings2Runs());
        match.setInnings2Wickets(next.innings2Wickets());
        match.setInnings2Balls(next.innings2Balls());
        match.setUpdatedAt(now);
        matchRepository.save(match);
        long tWriteNs = System.nanoTime();

        BallDto dto = BallDto.from(ballEntity);
        // Published strictly after DB commit; Redis failures are caught and never stop the simulator.
        eventPublisher.publishBallAfterCommit(dto);
        // Async commentary on bounded queue after commit; never delays balls.
        commentaryService.scheduleAfterCommit(dto);

        // Score predictions when an over ends OR when an innings ends mid-over.
        boolean overCompleted = next.currentOver() != generated.over();
        long scoreStartNs = System.nanoTime();
        if (overCompleted || next.inningsEnded()) {
            predictionScoringService.scoreCompletedOver(
                    match.getId(), match.getCurrentRunId(), generated.innings(), generated.over());
        }
        long scoreMs = (System.nanoTime() - scoreStartNs) / 1_000_000L;

        // Async innings summary (3 highlights, created once per innings) when an innings ends.
        if (next.inningsEnded()) {
            inningsSummaryService.scheduleAfterCommit(
                    match.getId(), match.getCurrentRunId(), generated.innings());
        }

        long lockMs = (tLockNs - tStartNs) / 1_000_000L;
        long loadMs = (tLoadNs - tLockNs) / 1_000_000L;
        long writeMs = (tWriteNs - tLoadNs) / 1_000_000L;
        long preCommitMs = (System.nanoTime() - tStartNs) / 1_000_000L;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    long totalCommitMs = (System.nanoTime() - tStartNs) / 1_000_000L;
                    long commitPhaseMs = Math.max(0L, totalCommitMs - preCommitMs);
                    if (totalCommitMs >= 150L) {
                        log.warn("Slow ball pipeline match={} seq={} lockMs={} loadMs={} writeMs={} scoreMs={} dbCommitMs={} totalMs={}",
                                matchId, nextSeq, lockMs, loadMs, writeMs, scoreMs, commitPhaseMs, totalCommitMs);
                    } else {
                        log.info("Ball timing match={} seq={} lockMs={} loadMs={} writeMs={} scoreMs={} dbCommitMs={} totalMs={}",
                                matchId, nextSeq, lockMs, loadMs, writeMs, scoreMs, commitPhaseMs, totalCommitMs);
                    }
                }
            });
        }
        return dto;
    }

    private State startNewRun(MatchEntity match, Instant now) {
        UUID oldRunId = match.getCurrentRunId();
        matchRunRepository.findById(oldRunId).ifPresent(oldRun -> {
            oldRun.markEnded(now);
            matchRunRepository.save(oldRun);
        });

        long newRunNumber = match.getRunNumber() + 1;
        UUID newRunId = UUID.randomUUID();
        matchRunRepository.save(new MatchRunEntity(newRunId, match.getId(), newRunNumber, true, now));

        match.setCurrentRunId(newRunId);
        match.setRunNumber(newRunNumber);
        match.setInnings(1);
        match.setCurrentOver(0);
        match.setBallInOver(0);
        match.setTargetRuns(null);
        match.setInnings1Runs(0);
        match.setInnings1Wickets(0);
        match.setInnings1Balls(0);
        match.setInnings2Runs(0);
        match.setInnings2Wickets(0);
        match.setInnings2Balls(0);
        match.setUpdatedAt(now);
        matchRepository.save(match);

        log.info("Started new run #{} ({}) for match '{}' at lastSeq={}",
                newRunNumber, newRunId, match.getId(), match.getLastSeq());
        return CricketEngine.initialState(match.getOversLimit());
    }
}
