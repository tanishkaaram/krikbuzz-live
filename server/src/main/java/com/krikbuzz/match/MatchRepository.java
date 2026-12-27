package com.krikbuzz.match;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * Spring Data JPA repository for Match entities.
 * Supports pessimistic row locking when recording balls or locking predictions.
 */
public interface MatchRepository extends JpaRepository<Match, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Match m where m.id = :id")
    Optional<Match> findByIdForUpdate(@Param("id") String id);

    @Query(value = "UPDATE matches SET last_seq = last_seq + 1, updated_at = NOW() WHERE id = :id RETURNING last_seq",
            nativeQuery = true)
    long incrementAndGetSeq(@Param("id") String id);
}
