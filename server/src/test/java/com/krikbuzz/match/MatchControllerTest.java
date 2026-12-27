package com.krikbuzz.match;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.EmbeddedPostgresTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MatchControllerTest extends EmbeddedPostgresTestSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbc;

    private String adminToken;

    @BeforeEach
    void setup() throws Exception {
        jdbc.update("DELETE FROM balls WHERE match_id = 'demo'");
        jdbc.update("UPDATE matches SET cycle = 1, last_seq = 0, current_innings = 1, target_runs = NULL WHERE id = 'demo'");

        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin@krikbuzz.test","password":"StrongAdminPass123!"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        adminToken = objectMapper.readTree(login.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void tracksRunsWicketsWidesNoBallsOversAndReplay() throws Exception {
        // Ball 1: 4 runs (legal) -> 4/0 in 0.1, RR 24.0
        simulate("""
                {"runsOffBat":4,"extraRuns":0,"extraType":"NONE","wicket":false}
                """)
                .andExpect(jsonPath("$.seq").value(1))
                .andExpect(jsonPath("$.scoreRuns").value(4))
                .andExpect(jsonPath("$.scoreWickets").value(0))
                .andExpect(jsonPath("$.overs").value("0.1"))
                .andExpect(jsonPath("$.runRate").value(24.0))
                .andExpect(jsonPath("$.legal").value(true));

        // Ball 2: wide (+1 run, NOT legal) -> 5/0 in 0.1, RR 30.0
        simulate("""
                {"runsOffBat":0,"extraRuns":1,"extraType":"WIDE","wicket":false}
                """)
                .andExpect(jsonPath("$.seq").value(2))
                .andExpect(jsonPath("$.scoreRuns").value(5))
                .andExpect(jsonPath("$.overs").value("0.1"))
                .andExpect(jsonPath("$.runRate").value(30.0))
                .andExpect(jsonPath("$.legal").value(false));

        // Ball 3: no-ball with 1 run off bat (+2 runs, NOT legal) -> 7/0 in 0.1, RR 42.0
        simulate("""
                {"runsOffBat":1,"extraRuns":1,"extraType":"NO_BALL","wicket":false}
                """)
                .andExpect(jsonPath("$.seq").value(3))
                .andExpect(jsonPath("$.scoreRuns").value(7))
                .andExpect(jsonPath("$.overs").value("0.1"))
                .andExpect(jsonPath("$.runRate").value(42.0))
                .andExpect(jsonPath("$.legal").value(false));

        // Ball 4: wicket (legal) -> 7/1 in 0.2, RR 21.0
        simulate("""
                {"runsOffBat":0,"extraRuns":0,"extraType":"NONE","wicket":true,"wicketType":"bowled"}
                """)
                .andExpect(jsonPath("$.seq").value(4))
                .andExpect(jsonPath("$.scoreRuns").value(7))
                .andExpect(jsonPath("$.scoreWickets").value(1))
                .andExpect(jsonPath("$.overs").value("0.2"))
                .andExpect(jsonPath("$.runRate").value(21.0));

        // Scoreboard via GET /api/matches reflects exact state
        mockMvc.perform(get("/api/matches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("demo"))
                .andExpect(jsonPath("$[0].runs").value(7))
                .andExpect(jsonPath("$[0].wickets").value(1))
                .andExpect(jsonPath("$[0].overs").value("0.2"))
                .andExpect(jsonPath("$[0].runRate").value(21.0))
                .andExpect(jsonPath("$[0].lastSeq").value(4));

        // Replay API since=2 returns seq 3 and 4 in order
        mockMvc.perform(get("/api/matches/demo/balls").param("since", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls.length()").value(2))
                .andExpect(jsonPath("$.balls[0].seq").value(3))
                .andExpect(jsonPath("$.balls[1].seq").value(4));
    }

    @Test
    void loopsAcrossTwoInningsAndKeepsSeqIncreasingAcrossCycles() throws Exception {
        // Use 1-over innings so we complete two innings quickly
        jdbc.update("UPDATE matches SET overs_per_innings = 1 WHERE id = 'demo'");
        try {
            // Innings 1: 6 legal balls scoring 1 each -> total 6, target 7
            for (int i = 0; i < 6; i++) {
                simulate("""
                        {"runsOffBat":1,"extraRuns":0,"extraType":"NONE","wicket":false}
                        """);
            }
            mockMvc.perform(get("/api/matches"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].cycle").value(1))
                    .andExpect(jsonPath("$[0].currentInnings").value(2))
                    .andExpect(jsonPath("$[0].targetRuns").value(7))
                    .andExpect(jsonPath("$[0].lastSeq").value(6));

            // Innings 2: 4 + 4 chases target 7 in 2 balls -> rolls to cycle 2, innings 1, seq keeps growing!
            simulate("""
                    {"runsOffBat":4,"extraRuns":0,"extraType":"NONE","wicket":false}
                    """);
            simulate("""
                    {"runsOffBat":4,"extraRuns":0,"extraType":"NONE","wicket":false}
                    """);

            mockMvc.perform(get("/api/matches"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].cycle").value(2))
                    .andExpect(jsonPath("$[0].currentInnings").value(1))
                    .andExpect(jsonPath("$[0].targetRuns").isEmpty())
                    .andExpect(jsonPath("$[0].lastSeq").value(8));

            // Next ball in cycle 2 gets seq 9
            MvcResult next = simulate("""
                    {"runsOffBat":2,"extraRuns":0,"extraType":"NONE","wicket":false}
                    """).andReturn();
            JsonNode ball = objectMapper.readTree(next.getResponse().getContentAsString());
            assertThat(ball.get("seq").asLong()).isEqualTo(9L);
            assertThat(ball.get("cycle").asInt()).isEqualTo(2);
            assertThat(ball.get("scoreRuns").asInt()).isEqualTo(2);
            assertThat(ball.get("overs").asText()).isEqualTo("0.1");
        } finally {
            jdbc.update("UPDATE matches SET overs_per_innings = 5 WHERE id = 'demo'");
        }
    }

    private org.springframework.test.web.servlet.ResultActions simulate(String json) throws Exception {
        return mockMvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk());
    }
}
