package com.krikbuzz.chat;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * JPA entity representing an approved fan chat message for a match.
 * Blocked messages are rejected with HTTP 422 and are never persisted here.
 */
@Entity
@Table(name = "chat_messages")
public class ChatMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String text;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected ChatMessage() {}

    public ChatMessage(String matchId, Long userId, String text) {
        this.matchId = matchId;
        this.userId = userId;
        this.text = text;
    }

    public Long getId() { return id; }
    public String getMatchId() { return matchId; }
    public Long getUserId() { return userId; }
    public String getText() { return text; }
    public Instant getCreatedAt() { return createdAt; }
}
