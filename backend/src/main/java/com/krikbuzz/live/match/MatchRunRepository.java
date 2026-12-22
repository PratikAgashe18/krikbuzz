package com.krikbuzz.live.match;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MatchRunRepository extends JpaRepository<MatchRunEntity, UUID> {

    List<MatchRunEntity> findByMatchIdOrderByRunNumberDesc(String matchId);
}
