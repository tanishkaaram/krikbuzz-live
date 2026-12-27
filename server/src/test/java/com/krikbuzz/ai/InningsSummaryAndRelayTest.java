package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.EmbeddedPostgresTestSupport;
import com.krikbuzz.match.Ball;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.ws.MatchHub;
import com.krikbuzz.ws.RedisRelay;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class InningsSummaryAndRelayTest extends EmbeddedPostgresTestSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MatchService matchService;
    @Autowired private InningsSummaryService summaryService;
    @Autowired private ObjectMapper objectMapper;

    @BeforeEach
    void setup() {
        jdbc.update("DELETE FROM innings_summaries WHERE match_id = 'demo'");
        jdbc.update("DELETE FROM balls WHERE match_id = 'demo'");
        jdbc.update("UPDATE matches SET cycle = 1, last_seq = 0, current_innings = 1, target_runs = NULL, overs_per_innings = 1 WHERE id = 'demo'");
    }

    @Test
    void generatesAndPersistsThreeHighlightsOncePerCompletedInnings() throws Exception {
        try {
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(4, 0, Ball.ExtraType.NONE, false, null, "V. Kohli", "M. Starc"));
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(6, 0, Ball.ExtraType.NONE, false, null, "V. Kohli", "M. Starc"));
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(0, 1, Ball.ExtraType.WIDE, false, null, "V. Kohli", "M. Starc"));
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(0, 0, Ball.ExtraType.NONE, true, "bowled", "V. Kohli", "M. Starc"));
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(1, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "M. Starc"));
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(2, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "M. Starc"));
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(0, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "M. Starc"));

            // Explicitly generate synchronously for deterministic assertion (async listener may already have inserted it)
            summaryService.generateAndSave("demo", 1, 1, "IND", "AUS");

            mockMvc.perform(get("/api/matches/demo/summaries"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].cycle").value(1))
                    .andExpect(jsonPath("$[0].innings").value(1))
                    .andExpect(jsonPath("$[0].totalRuns").value(14))
                    .andExpect(jsonPath("$[0].wickets").value(1))
                    .andExpect(jsonPath("$[0].highlights.length()").value(3));

            // Second call is ignored (one summary per cycle + innings)
            assertThat(summaryService.generateAndSave("demo", 1, 1, "IND", "AUS")).isEmpty();
        } finally {
            jdbc.update("UPDATE matches SET overs_per_innings = 5 WHERE id = 'demo'");
        }
    }

    @Test
    void redisRelaySkipsOwnMessagesAndForwardsRemoteMessages() throws Exception {
        MatchHub hub = mock(MatchHub.class);
        RedisRelay relay = new RedisRelay(null, objectMapper, hub);

        // Reflect into handleEnvelope to avoid needing a live Redis server in unit tests
        var method = RedisRelay.class.getDeclaredMethod("handleEnvelope", String.class);
        method.setAccessible(true);

        var idMethod = RedisRelay.class.getDeclaredMethod("getInstanceId");
        idMethod.setAccessible(true);
        String ownId = (String) idMethod.invoke(relay);

        String ownMsg = objectMapper.writeValueAsString(Map.of(
                "origin", ownId,
                "matchId", "demo",
                "payload", Map.of("type", "chat", "text", "self")
        ));
        method.invoke(relay, ownMsg);
        verify(hub, never()).broadcastEventLocal(any(), any());

        String remoteMsg = objectMapper.writeValueAsString(Map.of(
                "origin", "other-instance-id",
                "matchId", "demo",
                "payload", Map.of("type", "chat", "text", "from peer")
        ));
        method.invoke(relay, remoteMsg);
        verify(hub, times(1)).broadcastEventLocal(eq("demo"), any());
    }
}
