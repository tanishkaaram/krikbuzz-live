package com.krikbuzz.ai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

/**
 * Exposes the grounded "Ask the match" endpoint POST /api/matches/{id}/ask.
 * Returns only database-computed answers or explicit refusals for unsupported questions.
 */
@RestController
@RequestMapping("/api/matches/{id}/ask")
public class AskController {

    public record AskRequest(@NotBlank @Size(min = 1, max = 300) String question) {}

    private final AskService askService;

    public AskController(AskService askService) {
        this.askService = askService;
    }

    @PostMapping
    public AskService.AskResponse ask(@PathVariable String id, @Valid @RequestBody AskRequest req) {
        return askService.answer(id, req.question());
    }
}
