package com.krikbuzz.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.BallView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

/**
 * Optional Redis pub/sub bridge for scaling WebSocket fan-out across multiple server instances.
 * Enabled only when app.redis.enabled=true; tags messages with instanceId to avoid echo loops.
 */
@Configuration
@ConditionalOnProperty(name = "app.redis.enabled", havingValue = "true")
public class RedisRelay implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(RedisRelay.class);
    public static final String CHANNEL = "krikbuzz:match-events";

    private final String instanceId = UUID.randomUUID().toString();
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final MatchHub hub;

    public RedisRelay(StringRedisTemplate redis, ObjectMapper objectMapper, MatchHub hub) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.hub = hub;
        this.hub.attachRelay(this::publish);
    }

    public void publish(String matchId, Object payload) {
        try {
            String envelope = objectMapper.writeValueAsString(Map.of(
                    "origin", instanceId,
                    "matchId", matchId,
                    "payload", payload
            ));
            redis.convertAndSend(CHANNEL, envelope);
        } catch (Exception e) {
            log.warn("Redis publish failed: {}", e.getMessage());
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String raw = new String(message.getBody(), StandardCharsets.UTF_8);
        handleEnvelope(raw);
    }

    void handleEnvelope(String raw) {
        try {
            JsonNode envelope = objectMapper.readTree(raw);
            if (instanceId.equals(envelope.path("origin").asText())) {
                return; // Skip messages originated by this instance
            }
            String matchId = envelope.path("matchId").asText();
            JsonNode payload = envelope.path("payload");
            if (payload.isMissingNode() || matchId.isBlank()) {
                return;
            }
            if ("ball".equals(payload.path("type").asText())) {
                BallView ball = objectMapper.treeToValue(payload, BallView.class);
                hub.broadcastBallLocal(ball);
            } else {
                hub.broadcastEventLocal(matchId, payload);
            }
        } catch (Exception e) {
            log.debug("Ignoring malformed Redis relay message: {}", e.getMessage());
        }
    }

    @Bean
    public RedisMessageListenerContainer redisListenerContainer(RedisConnectionFactory factory) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(this, new ChannelTopic(CHANNEL));
        return container;
    }

    String getInstanceId() {
        return instanceId;
    }
}
