package com.krikbuzz.ws;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

/**
 * Plain Spring WebSocket handler mounted at /ws?matchId=<id>&since=<seq>.
 * Registers clients with MatchHub for replay-then-live fan-out and answers ping heartbeats.
 */
@Component
public class MatchWebSocketHandler extends TextWebSocketHandler {

    private final MatchHub hub;

    public MatchWebSocketHandler(MatchHub hub) {
        this.hub = hub;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        URI uri = session.getUri();
        var params = uri == null ? null : UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        String matchId = (params == null || params.getFirst("matchId") == null || params.getFirst("matchId").isBlank())
                ? "demo"
                : params.getFirst("matchId").trim();
        long since = 0L;
        if (params != null && params.getFirst("since") != null) {
            try {
                since = Math.max(0L, Long.parseLong(params.getFirst("since").trim()));
            } catch (NumberFormatException ignored) {
                since = 0L;
            }
        }
        hub.registerAndReplay(session, matchId, since);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        if (payload != null && payload.contains("\"ping\"")) {
            hub.sendPong(session);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        hub.remove(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        hub.remove(session);
    }
}
