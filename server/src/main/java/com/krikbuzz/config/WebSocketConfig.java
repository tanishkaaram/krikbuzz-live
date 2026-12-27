package com.krikbuzz.config;

import com.krikbuzz.ws.MatchWebSocketHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.Arrays;

/**
 * Registers the plain Spring WebSocket handler at /ws (not STOMP).
 * Allows configured frontend origins while supporting standard WebSocket upgrades.
 */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final MatchWebSocketHandler handler;
    private final AppProps props;

    public WebSocketConfig(MatchWebSocketHandler handler, AppProps props) {
        this.handler = handler;
        this.props = props;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        String[] origins = Arrays.stream(props.cors().allowedOrigins().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        registry.addHandler(handler, "/ws")
                .setAllowedOriginPatterns(origins.length == 0 ? new String[]{"*"} : origins);
    }
}
