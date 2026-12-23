package com.jw.backend.roast;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MatchRoastRepository extends JpaRepository<MatchRoast, Long> {
    Optional<MatchRoast> findByMatchIdAndTeamId(String matchId, int teamId);
}
