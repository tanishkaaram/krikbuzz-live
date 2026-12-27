package com.krikbuzz.ai;

import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Moderates fan chat messages using Gemini with a deterministic word-filter fallback.
 * Flags abusive or harassing text so ChatService rejects it with HTTP 422.
 */
@Service
public class ModerationService {

    public record ModerationResult(boolean allowed, String reason, String source) {}

    private static final Pattern BLOCKED_WORDS = Pattern.compile(
            "\\b(idiot|stupid|moron|loser|shut up|kill yourself|kys|hate you|bastard|bitch|fuck|fucking|shit|asshole|slut|whore|scum|die|abuse|fraud|trash|garbage)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private final GeminiClient gemini;

    public ModerationService(GeminiClient gemini) {
        this.gemini = gemini;
    }

    public ModerationResult check(String text) {
        if (text == null || text.isBlank()) {
            return new ModerationResult(false, "Message cannot be empty", "filter");
        }
        // Always enforce fast local filter first so blatant abuse is blocked even if AI fails.
        if (BLOCKED_WORDS.matcher(text).find()) {
            return new ModerationResult(false, "Message violates community guidelines", "filter");
        }

        if (gemini.isConfigured()) {
            String prompt = """
                    You are a strict sports fan chat moderator.
                    Reply with ONLY one word: ALLOW or BLOCK.
                    BLOCK any abuse, insults, slurs, harassment, threats, hate speech, or spam.
                    ALLOW normal cricket banter, cheering, and match discussion.
                    Message: "%s"
                    """.formatted(text.replace("\"", "'"));
            Optional<String> reply = gemini.generateText(prompt, 8);
            if (reply.isPresent()) {
                String verdict = reply.get().toUpperCase();
                if (verdict.contains("BLOCK")) {
                    return new ModerationResult(false, "Message flagged by moderation", "ai");
                }
                if (verdict.contains("ALLOW")) {
                    return new ModerationResult(true, null, "ai");
                }
            }
        }
        return new ModerationResult(true, null, "filter");
    }
}
