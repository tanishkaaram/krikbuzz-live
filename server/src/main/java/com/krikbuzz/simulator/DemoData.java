package com.krikbuzz.simulator;

import java.util.List;

/**
 * Provides deterministic player rosters for the looping IND vs AUS demo match.
 * Selects batters and bowlers based on innings, wickets fallen, and over number.
 */
public final class DemoData {

    private DemoData() {}

    public static final String DEMO_MATCH_ID = "demo";

    public static final List<String> IND_BATTERS = List.of(
            "R. Sharma", "Y. Jaiswal", "V. Kohli", "S. Yadav", "H. Pandya",
            "R. Pant", "R. Jadeja", "A. Patel", "J. Bumrah", "M. Shami", "K. Yadav"
    );

    public static final List<String> AUS_BATTERS = List.of(
            "T. Head", "M. Marsh", "S. Smith", "G. Maxwell", "M. Stoinis",
            "J. Inglis", "T. David", "P. Cummins", "M. Starc", "A. Zampa", "J. Hazlewood"
    );

    public static final List<String> IND_BOWLERS = List.of(
            "J. Bumrah", "M. Shami", "H. Pandya", "K. Yadav", "A. Patel"
    );

    public static final List<String> AUS_BOWLERS = List.of(
            "M. Starc", "P. Cummins", "J. Hazlewood", "A. Zampa", "G. Maxwell"
    );

    public static final List<String> WICKET_TYPES = List.of(
            "caught", "bowled", "lbw", "caught behind"
    );

    public static String batterFor(int innings, int wicketsFallen) {
        List<String> lineup = innings == 1 ? IND_BATTERS : AUS_BATTERS;
        return lineup.get(Math.min(wicketsFallen, lineup.size() - 1));
    }

    public static String bowlerFor(int innings, int overNumber) {
        List<String> bowlers = innings == 1 ? AUS_BOWLERS : IND_BOWLERS;
        return bowlers.get(Math.max(0, overNumber - 1) % bowlers.size());
    }
}
