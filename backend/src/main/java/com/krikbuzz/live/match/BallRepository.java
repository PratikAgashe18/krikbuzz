package com.krikbuzz.live.match;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BallRepository extends JpaRepository<BallEntity, UUID> {

    List<BallEntity> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, long since);

    List<BallEntity> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, long since, Pageable pageable);

    List<BallEntity> findByMatchIdAndSeqGreaterThanAndSeqLessThanOrderBySeqAsc(String matchId, long afterSeq, long beforeSeq);

    List<BallEntity> findByMatchIdAndRunIdOrderBySeqAsc(String matchId, UUID runId);

    List<BallEntity> findByMatchIdAndRunIdAndInningsOrderBySeqAsc(String matchId, UUID runId, int innings);
}
