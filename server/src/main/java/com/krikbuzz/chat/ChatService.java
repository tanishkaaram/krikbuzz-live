package com.krikbuzz.chat;

import com.krikbuzz.ai.ModerationService;
import com.krikbuzz.auth.JwtService;
import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.ws.MatchHub;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Enforces rate limits and moderation before saving and broadcasting fan chat messages.
 * Rejects rapid bursts with 429 and abusive messages with 422 without persisting them.
 */
@Service
public class ChatService {

    public record ChatMessageView(
            String type,
            Long id,
            String matchId,
            Long userId,
            String name,
            String text,
            Instant createdAt
    ) {}

    private final ChatMessageRepository messages;
    private final MatchRepository matches;
    private final ChatRateLimiter rateLimiter;
    private final ModerationService moderation;
    private final MatchHub hub;
    private final JdbcTemplate jdbc;

    public ChatService(
            ChatMessageRepository messages,
            MatchRepository matches,
            ChatRateLimiter rateLimiter,
            ModerationService moderation,
            MatchHub hub,
            JdbcTemplate jdbc
    ) {
        this.messages = messages;
        this.matches = matches;
        this.rateLimiter = rateLimiter;
        this.moderation = moderation;
        this.hub = hub;
        this.jdbc = jdbc;
    }

    @Transactional
    public ChatMessageView postMessage(String matchId, JwtService.AuthUser user, String rawText) {
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty() || text.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Chat message must be 1 to 500 characters");
        }
        if (!rateLimiter.allow(user.id(), matchId)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded: max 5 messages per 10 seconds");
        }
        ModerationService.ModerationResult result = moderation.check(text);
        if (!result.allowed()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, result.reason());
        }

        ChatMessage saved = messages.save(new ChatMessage(matchId, user.id(), text));
        ChatMessageView view = new ChatMessageView(
                "chat",
                saved.getId(),
                saved.getMatchId(),
                saved.getUserId(),
                user.name(),
                saved.getText(),
                saved.getCreatedAt()
        );
        hub.broadcastEvent(matchId, view);
        return view;
    }

    @Transactional(readOnly = true)
    public List<ChatMessageView> recentMessages(String matchId) {
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found: " + matchId);
        }
        return jdbc.query("""
                SELECT id, match_id, user_id, name, text, created_at FROM (
                    SELECT c.id, c.match_id, c.user_id, u.name, c.text, c.created_at
                    FROM chat_messages c
                    JOIN users u ON u.id = c.user_id
                    WHERE c.match_id = ?
                    ORDER BY c.created_at DESC
                    LIMIT 50
                ) recent
                ORDER BY created_at ASC, id ASC
                """,
                (rs, rowNum) -> new ChatMessageView(
                        "chat",
                        rs.getLong("id"),
                        rs.getString("match_id"),
                        rs.getLong("user_id"),
                        rs.getString("name"),
                        rs.getString("text"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                matchId
        );
    }
}
