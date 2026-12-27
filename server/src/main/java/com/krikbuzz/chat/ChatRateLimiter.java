package com.krikbuzz.chat;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe sliding-window rate limiter allowing 5 chat messages per 10 seconds.
 * Tracks timestamps per user and match to enforce fairness server-side.
 */
@Component
public class ChatRateLimiter {

    private static final int MAX_MESSAGES = 5;
    private static final long WINDOW_MS = 10_000L;

    private final Map<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    public boolean allow(Long userId, String matchId) {
        return allowAt(userId, matchId, System.currentTimeMillis());
    }

    boolean allowAt(Long userId, String matchId, long nowMs) {
        String key = matchId + ":" + userId;
        Deque<Long> timestamps = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            long cutoff = nowMs - WINDOW_MS;
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= MAX_MESSAGES) {
                return false;
            }
            timestamps.addLast(nowMs);
            return true;
        }
    }

    void clear() {
        windows.clear();
    }
}
