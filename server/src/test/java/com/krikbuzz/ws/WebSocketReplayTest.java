package com.krikbuzz.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.EmbeddedPostgresTestSupport;
import com.krikbuzz.match.Ball;
import com.krikbuzz.match.BallView;
import com.krikbuzz.match.MatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebSocketReplayTest extends EmbeddedPostgresTestSupport {

    @LocalServerPort private int port;
    @Autowired private MatchService matchService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper objectMapper;

    @BeforeEach
    void resetMatch() {
        jdbc.update("DELETE FROM balls WHERE match_id = 'demo'");
        jdbc.update("UPDATE matches SET cycle = 1, last_seq = 0, current_innings = 1, target_runs = NULL WHERE id = 'demo'");
    }

    @Test
    void replaysMissedBallsAndDeliversLiveTo50ClientsUnderOneSecond() throws Exception {
        // Seed 3 balls before clients connect
        for (int i = 0; i < 3; i++) {
            matchService.recordDelivery("demo", new MatchService.DeliveryInput(1, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "M. Starc"));
        }

        HttpClient http = HttpClient.newHttpClient();
        int clientCount = 50;
        List<List<Long>> receivedByClient = new ArrayList<>();
        List<WebSocket> sockets = new ArrayList<>();
        CountDownLatch allLiveBall = new CountDownLatch(clientCount);

        for (int i = 0; i < clientCount; i++) {
            List<Long> seqs = Collections.synchronizedList(new ArrayList<>());
            receivedByClient.add(seqs);
            // Half start from since=0 (expect 1,2,3 replayed), half from since=1 (expect 2,3 replayed)
            long since = (i < 25) ? 0L : 1L;
            WebSocket ws = http.newWebSocketBuilder()
                    .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=" + since), new WebSocket.Listener() {
                        @Override
                        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                            try {
                                JsonNode json = objectMapper.readTree(data.toString());
                                if ("ball".equals(json.path("type").asText())) {
                                    long seq = json.get("seq").asLong();
                                    seqs.add(seq);
                                    if (seq == 5L) {
                                        allLiveBall.countDown();
                                    }
                                }
                            } catch (Exception ignored) {
                            }
                            webSocket.request(1);
                            return null;
                        }
                    })
                    .join();
            sockets.add(ws);
        }

        // Give replay frames a brief moment to settle
        Thread.sleep(300);

        // Broadcast 2 live balls and measure latency for all 50 clients
        long startNs = System.nanoTime();
        matchService.recordDelivery("demo", new MatchService.DeliveryInput(4, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "M. Starc"));
        matchService.recordDelivery("demo", new MatchService.DeliveryInput(6, 0, Ball.ExtraType.NONE, false, null, "R. Sharma", "M. Starc"));

        boolean delivered = allLiveBall.await(1, TimeUnit.SECONDS);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
        assertThat(delivered).as("All 50 clients received live seq=5 within 1s (took %dms)", elapsedMs).isTrue();
        assertThat(elapsedMs).isLessThan(1000L);

        // Verify zero gaps, zero duplicates, strict ascending order
        for (int i = 0; i < clientCount; i++) {
            List<Long> expected = (i < 25) ? List.of(1L, 2L, 3L, 4L, 5L) : List.of(2L, 3L, 4L, 5L);
            assertThat(receivedByClient.get(i)).as("client %d", i).isEqualTo(expected);
        }

        // Reconnect one client from since=3 and verify it only receives 4,5 (no dupes)
        List<Long> reconnected = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch replayLatch = new CountDownLatch(2);
        WebSocket reconWs = http.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=3"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        try {
                            JsonNode json = objectMapper.readTree(data.toString());
                            if ("ball".equals(json.path("type").asText())) {
                                reconnected.add(json.get("seq").asLong());
                                replayLatch.countDown();
                            }
                        } catch (Exception ignored) {
                        }
                        webSocket.request(1);
                        return null;
                    }
                }).join();

        assertThat(replayLatch.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(reconnected).isEqualTo(List.of(4L, 5L));

        // Ping / pong heartbeat check
        CountDownLatch pongLatch = new CountDownLatch(1);
        WebSocket pingWs = http.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=5"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        if (data.toString().contains("\"pong\"")) {
                            pongLatch.countDown();
                        }
                        webSocket.request(1);
                        return null;
                    }
                }).join();
        pingWs.sendText("{\"type\":\"ping\"}", true).join();
        assertThat(pongLatch.await(2, TimeUnit.SECONDS)).isTrue();

        reconWs.sendClose(WebSocket.NORMAL_CLOSURE, "done");
        pingWs.sendClose(WebSocket.NORMAL_CLOSURE, "done");
        for (WebSocket ws : sockets) {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "done");
        }
    }

    @Test
    void bufferDeduplicatesOverlappingBallDuringReplay() throws Exception {
        // Direct unit verification of MatchHub buffering semantics with an overlapping seq
        List<String> sent = new ArrayList<>();
        org.springframework.web.socket.WebSocketSession fake = (org.springframework.web.socket.WebSocketSession)
                java.lang.reflect.Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class[]{org.springframework.web.socket.WebSocketSession.class},
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "getId": return "fake-1";
                                case "isOpen": return true;
                                case "sendMessage":
                                    sent.add(((org.springframework.web.socket.TextMessage) args[0]).getPayload());
                                    return null;
                                default: return null;
                            }
                        });

        MatchHub.ClientState state = new MatchHub.ClientState(fake, "demo", 1L);
        BallView b2 = sampleBall(2L);
        BallView b3 = sampleBall(3L);
        BallView b4 = sampleBall(4L);

        // Live ball 3 and 4 arrive while buffering
        state.buffer.addLast(b3);
        state.buffer.addLast(b4);

        // Replay sends 2 and 3 directly before flushing buffer
        state.lastSentSeq = 3L;
        sent.add("replay:2");
        sent.add("replay:3");

        MatchHub hub = new MatchHub(null, objectMapper);
        hub.flushBufferAndGoLive(state);

        // Only seq=4 should have been flushed (seq=3 skipped as duplicate!)
        assertThat(sent).hasSize(3);
        assertThat(sent.get(2)).contains("\"seq\":4");
        assertThat(state.buffering).isFalse();
        assertThat(state.lastSentSeq).isEqualTo(4L);
    }

    private BallView sampleBall(long seq) {
        return new BallView("ball", "demo", seq, 1, 1, 1, (int) seq, 1, 0, 1,
                "none", true, false, null, "R. Sharma", "M. Starc", (int) seq, 0,
                (int) seq, "0." + seq, 6.0, null, "pending", Instant.now());
    }
}
