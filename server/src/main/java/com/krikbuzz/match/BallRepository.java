package com.krikbuzz.match;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for sequenced Ball deliveries.
 * Supports replay queries, current innings snapshots, and over-level aggregation.
 */
public interface BallRepository extends JpaRepository<Ball, Long> {

    List<Ball> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, long sinceSeq);

    Optional<Ball> findTopByMatchIdAndCycleAndInningsOrderBySeqDesc(String matchId, int cycle, int innings);

    List<Ball> findByMatchIdAndCycleAndInningsAndOverNumberOrderBySeqAsc(
            String matchId, int cycle, int innings, int overNumber);

    List<Ball> findByMatchIdAndCycleOrderBySeqAsc(String matchId, int cycle);

    boolean existsByMatchIdAndCycleAndInningsAndOverNumberGreaterThanEqual(
            String matchId, int cycle, int innings, int overNumber);

    @Query("select coalesce(sum(b.totalRuns), 0) from Ball b " +
            "where b.matchId = :matchId and b.cycle = :cycle and b.innings = :innings and b.overNumber = :overNumber")
    int sumRunsInOver(
            @Param("matchId") String matchId,
            @Param("cycle") int cycle,
            @Param("innings") int innings,
            @Param("overNumber") int overNumber);

    Optional<Ball> findByMatchIdAndSeq(String matchId, long seq);
}
