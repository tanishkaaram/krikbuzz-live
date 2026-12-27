package com.krikbuzz.prediction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.EmbeddedPostgresTestSupport;
import com.krikbuzz.match.Ball;
import com.krikbuzz.match.MatchService;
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
class PredictionAndChatTest extends EmbeddedPostgresTestSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MatchService matchService;
    @Autowired private PredictionService predictionService;

    private String fanAToken;
    private String fanBToken;
    private String fanCToken;

    @BeforeEach
    void setup() throws Exception {
        jdbc.update("DELETE FROM chat_messages WHERE match_id = 'demo'");
        jdbc.update("DELETE FROM predictions WHERE match_id = 'demo'");
        jdbc.update("DELETE FROM scored_overs WHERE match_id = 'demo'");
        jdbc.update("DELETE FROM balls WHERE match_id = 'demo'");
        jdbc.update("UPDATE matches SET cycle = 1, last_seq = 0, current_innings = 1, target_runs = NULL, overs_per_innings = 5 WHERE id = 'demo'");

        fanAToken = signupOrLogin("pred_a@test.com", "Alice");
        fanBToken = signupOrLogin("pred_b@test.com", "Bob");
        fanCToken = signupOrLogin("pred_c@test.com", "Carol");
    }

    @Test
    void enforcesDuplicateCheckLockingScoringOnceAndLeaderboard() throws Exception {
        // Alice predicts 6-10 (exact), Bob predicts 0-5 (adjacent), Carol predicts 11+ (miss)
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + fanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"innings":1,"over":1,"bucket":"6-10"}
                                """))
                .andExpect(status().isCreated());

        // Duplicate prediction for same user/match/cycle/innings/over -> 409
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + fanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"innings":1,"over":1,"bucket":"0-5"}
                                """))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + fanBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"innings":1,"over":1,"bucket":"0-5"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + fanCToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"innings":1,"over":1,"bucket":"11+"}
                                """))
                .andExpect(status().isCreated());

        // Start over 1 (first ball = 2 runs) -> over 1 is now locked!
        matchService.recordDelivery("demo", new MatchService.DeliveryInput(2, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "M. Starc"));

        // Prediction after over started -> 409
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + fanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"innings":1,"over":1,"bucket":"6-10"}
                                """))
                .andExpect(status().isConflict());

        // Complete over 1: 5 more legal balls scoring 1 each => total 7 runs (bucket 6-10)
        for (int i = 0; i < 5; i++) {
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(1, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "M. Starc"));
        }

        // Calling scoreOverOnce again is a no-op (scored exactly once)
        assertThat(predictionService.scoreOverOnce("demo", 1, 1, 1)).isFalse();

        // Leaderboard after over 1 (actual 6-10): Alice 10 (exact), Bob 3 (adjacent), Carol 3 (adjacent)
        mockMvc.perform(get("/api/matches/demo/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Alice"))
                .andExpect(jsonPath("$[0].points").value(10))
                .andExpect(jsonPath("$[1].name").value("Bob"))
                .andExpect(jsonPath("$[1].points").value(3))
                .andExpect(jsonPath("$[2].name").value("Carol"))
                .andExpect(jsonPath("$[2].points").value(3));

        // Over 2 predictions before over 2 starts: Alice 0-5 (distance 2 -> 0), Bob 6-10 (adj -> 3), Carol 11+ (exact -> 10)
        for (String[] pair : new String[][]{{fanAToken, "0-5"}, {fanBToken, "6-10"}, {fanCToken, "11+"}}) {
            mockMvc.perform(post("/api/matches/demo/predictions")
                            .header("Authorization", "Bearer " + pair[0])
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"innings\":1,\"over\":2,\"bucket\":\"" + pair[1] + "\"}"))
                    .andExpect(status().isCreated());
        }
        for (int i = 0; i < 6; i++) {
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(2, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "P. Cummins"));
        }

        // Totals after over 2 (actual 12 -> 11+): Carol 13, Alice 10, Bob 6
        mockMvc.perform(get("/api/matches/demo/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Carol"))
                .andExpect(jsonPath("$[0].points").value(13))
                .andExpect(jsonPath("$[1].name").value("Alice"))
                .andExpect(jsonPath("$[1].points").value(10))
                .andExpect(jsonPath("$[2].name").value("Bob"))
                .andExpect(jsonPath("$[2].points").value(6));
    }

    @Test
    void enforcesChatModeration422AndRateLimit5Per10Seconds() throws Exception {
        // Abusive message -> 422 and NOT stored
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + fanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":"You are such an idiot"}
                                """))
                .andExpect(status().isUnprocessableEntity());

        Integer storedAfterBlock = jdbc.queryForObject("SELECT COUNT(*) FROM chat_messages WHERE match_id = 'demo'", Integer.class);
        assertThat(storedAfterBlock).isZero();

        // 5 clean messages allowed within 10s, 6th rejected with 429
        for (int i = 1; i <= 5; i++) {
            mockMvc.perform(post("/api/matches/demo/chat")
                            .header("Authorization", "Bearer " + fanBToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"text\":\"Great shot #" + i + "!\"}"))
                    .andExpect(status().isCreated());
        }
        mockMvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + fanBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":"Sixth message should be limited"}
                                """))
                .andExpect(status().isTooManyRequests());

        mockMvc.perform(get("/api/matches/demo/chat"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5));
    }

    private String signupOrLogin(String email, String name) throws Exception {
        String body = "{\"email\":\"" + email + "\",\"password\":\"password123\",\"name\":\"" + name + "\"}";
        MvcResult signup = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        if (signup.getResponse().getStatus() == 201) {
            return objectMapper.readTree(signup.getResponse().getContentAsString()).get("token").asText();
        }
        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(login.getResponse().getContentAsString()).get("token").asText();
    }
}
