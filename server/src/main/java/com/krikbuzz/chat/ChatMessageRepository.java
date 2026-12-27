package com.krikbuzz.chat;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

/**
 * Spring Data JPA repository for persisted fan chat messages.
 * Loads the most recent messages for a match when a fan opens the chat tab.
 */
public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findTop50ByMatchIdOrderByCreatedAtDesc(String matchId);
}
