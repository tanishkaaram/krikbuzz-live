package com.krikbuzz.match;

import com.krikbuzz.simulator.BallSimulator;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Exposes match listing, ball replay feed, and admin-only simulation endpoints.
 * SecurityConfig enforces ROLE_ADMIN on POST /api/matches/{id}/simulate.
 */
@RestController
@RequestMapping("/api/matches")
public class MatchController {

    public record SimulateRequest(
            Integer runsOffBat,
            Integer extraRuns,
            String extraType,
            Boolean wicket,
            String wicketType,
            String batsman,
            String bowler
    ) {}

    private final MatchService matchService;
    private final BallSimulator simulator;

    public MatchController(MatchService matchService, BallSimulator simulator) {
        this.matchService = matchService;
        this.simulator = simulator;
    }

    @GetMapping
    public List<MatchView> listMatches() {
        return matchService.listMatches();
    }

    @GetMapping("/{id}/balls")
    public Map<String, List<BallView>> getBalls(
            @PathVariable String id,
            @RequestParam(name = "since", defaultValue = "0") long since
    ) {
        return matchService.getBallsSince(id, since);
    }

    @PostMapping("/{id}/simulate")
    public BallView simulate(
            @PathVariable String id,
            @RequestBody(required = false) SimulateRequest req
    ) {
        if (req == null) {
            return simulator.bowlNext(id);
        }
        Ball.ExtraType extraType = Ball.ExtraType.NONE;
        if (req.extraType() != null && !req.extraType().isBlank()) {
            extraType = Ball.ExtraType.valueOf(req.extraType().trim().toUpperCase());
        }
        return simulator.bowlCustom(
                id,
                req.runsOffBat() == null ? 0 : req.runsOffBat(),
                req.extraRuns() == null ? 0 : req.extraRuns(),
                extraType,
                Boolean.TRUE.equals(req.wicket()),
                req.wicketType(),
                req.batsman(),
                req.bowler()
        );
    }
}
