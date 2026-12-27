package com.krikbuzz.chat;

import com.krikbuzz.auth.JwtService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Exposes REST endpoints for listing recent match chat and posting moderated messages.
 * Requires authentication to post and attaches the verified JWT user identity.
 */
@RestController
@RequestMapping("/api/matches/{id}/chat")
public class ChatController {

    public record ChatRequest(
            @NotBlank @Size(min = 1, max = 500) String text
    ) {}

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping
    public List<ChatService.ChatMessageView> list(@PathVariable String id) {
        return chatService.recentMessages(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChatService.ChatMessageView post(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthUser user,
            @Valid @RequestBody ChatRequest req
    ) {
        return chatService.postMessage(id, user, req.text());
    }
}
