package com.krikbuzz.ai;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Exposes recent grounded innings summaries for a match.
 * Returns up to the 6 latest completed innings with 3 highlights each.
 */
@RestController
@RequestMapping("/api/matches/{id}/summaries")
public class InningsSummaryController {

    private final InningsSummaryService summaryService;

    public InningsSummaryController(InningsSummaryService summaryService) {
        this.summaryService = summaryService;
    }

    @GetMapping
    public List<InningsSummaryService.SummaryView> list(@PathVariable String id) {
        return summaryService.recentSummaries(id);
    }
}
