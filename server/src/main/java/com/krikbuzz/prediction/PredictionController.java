package com.krikbuzz.prediction;

import com.krikbuzz.auth.JwtService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Exposes prediction submission, user prediction history, and leaderboard endpoints.
 * Derives the acting user id exclusively from the verified JWT principal.
 */
@RestController
@RequestMapping("/api/matches/{id}")
public class PredictionController {

    public record PredictRequest(
            @Min(1) int innings,
            @Min(1) int over,
            @NotBlank String bucket
    ) {}

    private final PredictionService predictionService;

    public PredictionController(PredictionService predictionService) {
        this.predictionService = predictionService;
    }

    @PostMapping("/predictions")
    @ResponseStatus(HttpStatus.CREATED)
    public PredictionService.PredictionView predict(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthUser user,
            @Valid @RequestBody PredictRequest req
    ) {
        return predictionService.submit(user.id(), id, req.innings(), req.over(), req.bucket());
    }

    @GetMapping("/predictions/me")
    public List<PredictionService.PredictionView> myPredictions(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthUser user
    ) {
        return predictionService.getUserPredictions(user.id(), id);
    }

    @GetMapping("/leaderboard")
    public List<PredictionService.LeaderboardEntry> leaderboard(@PathVariable String id) {
        return predictionService.getLeaderboard(id);
    }
}
