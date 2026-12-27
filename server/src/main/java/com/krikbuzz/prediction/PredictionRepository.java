package com.krikbuzz.prediction;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

/**
 * Spring Data JPA repository for fan predictions.
 * Supports duplicate checks and per-user history queries.
 */
public interface PredictionRepository extends JpaRepository<Prediction, Long> {
    boolean existsByUserIdAndMatchIdAndCycleAndInningsAndOverNumber(
            Long userId, String matchId, int cycle, int innings, int overNumber);

    List<Prediction> findByUserIdAndMatchIdOrderByCreatedAtDesc(Long userId, String matchId);
}
