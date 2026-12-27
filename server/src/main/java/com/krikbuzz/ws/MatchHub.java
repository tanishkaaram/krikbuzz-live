package com.krikbuzz.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.Ball;
import com.krikbuzz.match.BallRecordedEvent;
import com.krikbuzz.match.BallRepository;
import com.krikbuzz.match.BallView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.BiConsumer;

/**
 * Manages live WebSocket subscribers per match with buffer-replay-flush ordering.
 * Sends heartbeats periodically and fans out balls, chat, and commentary updates without duplicates.
 */
@Component
public class MatchHub {

    private static final Logger log = LoggerFactory.getLogger(MatchHub.class);

    static final class ClientState {
        final WebSocketSession session;
        final String matchId;
        final Deque<BallView> buffer = new ArrayDeque<>();
        boolean buffering = true;
        long lastSentSeq;

        ClientState(WebSocketSession session, String matchId, long sinceSeq) {
            this.session = new ConcurrentWebSocketSessionDecorator(session, 5000, 64 * 1024);
            this.matchId = matchId;
            this.lastSentSeq = Math.max(0L, sinceSeq);
        }
    }

    private final BallRepository balls;
    private final ObjectMapper objectMapper;
    private final Map<String, Set<ClientState>> subscribers = new ConcurrentHashMap<>();
    private final Map<String, ClientState> bySessionId = new ConcurrentHashMap<>();
    private volatile BiConsumer<String, Object> relayPublisher;

    public MatchHub(BallRepository balls, ObjectMapper objectMapper) {
        this.balls = balls;
        this.objectMapper = objectMapper;
    }

    public void attachRelay(BiConsumer<String, Object> publisher) {
        this.relayPublisher = publisher;
    }

    public void registerAndReplay(WebSocketSession rawSession, String matchId, long sinceSeq) {
        ClientState client = new ClientState(rawSession, matchId, sinceSeq);
        // 1. Register in buffering mode BEFORE reading from DB so no live balls can slip through.
        bySessionId.put(rawSession.getId(), client);
        subscribers.computeIfAbsent(matchId, k -> new CopyOnWriteArraySet<>()).add(client);

        try {
            // 2. Load and send all missed balls from Postgres in ascending seq order.
            List<BallView> missed = balls.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, client.lastSentSeq)
                    .stream()
                    .map(BallView::from)
                    .toList();

            for (BallView ball : missed) {
                sendBallIfNew(client, ball);
            }

            // 3. Flush buffered live balls, skipping any already replayed, then switch to live mode.
            flushBufferAndGoLive(client);
        } catch (Exception e) {
            log.warn("Replay failed for session {}: {}", rawSession.getId(), e.getMessage());
            remove(rawSession);
        }
    }

    void flushBufferAndGoLive(ClientState client) {
        synchronized (client) {
            while (!client.buffer.isEmpty()) {
                BallView buffered = client.buffer.pollFirst();
                sendBallLocked(client, buffered);
            }
            client.buffering = false;
        }
    }

    public void remove(WebSocketSession session) {
        ClientState removed = bySessionId.remove(session.getId());
        if (removed != null) {
            Set<ClientState> set = subscribers.get(removed.matchId);
            if (set != null) {
                set.remove(removed);
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBallRecorded(BallRecordedEvent event) {
        broadcastBall(event.ball());
    }

    public void broadcastBall(BallView ball) {
        broadcastBallLocal(ball);
        BiConsumer<String, Object> relay = relayPublisher;
        if (relay != null) {
            relay.accept(ball.matchId(), ball);
        }
    }

    public void broadcastBallLocal(BallView ball) {
        Set<ClientState> set = subscribers.get(ball.matchId());
        if (set == null || set.isEmpty()) {
            return;
        }
        for (ClientState client : set) {
            sendBallIfNew(client, ball);
        }
    }

    public void broadcastEvent(String matchId, Object payload) {
        broadcastEventLocal(matchId, payload);
        BiConsumer<String, Object> relay = relayPublisher;
        if (relay != null) {
            relay.accept(matchId, payload);
        }
    }

    public void broadcastEventLocal(String matchId, Object payload) {
        Set<ClientState> set = subscribers.get(matchId);
        if (set == null || set.isEmpty()) {
            return;
        }
        String json = toJson(payload);
        for (ClientState client : set) {
            sendTextSafe(client, json);
        }
    }

    public void sendPong(WebSocketSession session) {
        ClientState client = bySessionId.get(session.getId());
        if (client != null) {
            sendTextSafe(client, "{\"type\":\"pong\",\"ts\":" + System.currentTimeMillis() + "}");
        }
    }

    @Scheduled(fixedRate = 15000, initialDelay = 15000)
    public void sendHeartbeat() {
        String ping = "{\"type\":\"ping\",\"ts\":" + System.currentTimeMillis() + "}";
        for (ClientState client : bySessionId.values()) {
            sendTextSafe(client, ping);
        }
    }

    public int connectionCount(String matchId) {
        Set<ClientState> set = subscribers.get(matchId);
        return set == null ? 0 : set.size();
    }

    private void sendBallIfNew(ClientState client, BallView ball) {
        synchronized (client) {
            if (client.buffering) {
                client.buffer.addLast(ball);
                return;
            }
            sendBallLocked(client, ball);
        }
    }

    private void sendBallLocked(ClientState client, BallView ball) {
        if (ball.seq() <= client.lastSentSeq) {
            return;
        }
        sendTextSafe(client, toJson(ball));
        client.lastSentSeq = ball.seq();
    }

    private void sendTextSafe(ClientState client, String json) {
        if (!client.session.isOpen()) {
            return;
        }
        try {
            client.session.sendMessage(new TextMessage(json));
        } catch (IOException | IllegalStateException e) {
            log.debug("Closing broken WebSocket session {}: {}", client.session.getId(), e.getMessage());
            Set<ClientState> set = subscribers.get(client.matchId);
            if (set != null) {
                set.remove(client);
            }
            bySessionId.remove(client.session.getId());
        }
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize WebSocket message", e);
        }
    }
}
