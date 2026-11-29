package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.util.PhoneNumbers;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * RN-26: a messages-per-minute limit per phone number. A sliding window kept in memory (no Redis). With several
 * instances each one counts on its own, which still caps abuse at (limit x instances).
 */
@Service
public class InboundRateLimiter {

    private static final long WINDOW_MS = 60_000;
    private static final int PRUNE_ABOVE = 1_000;

    /** RN-26: messages accepted per phone number per minute; the rest are dropped. A business rule, not a setting. */
    static final int MESSAGES_PER_MINUTE = 20;

    private final Map<String, Deque<Long>> hits = new HashMap<>();
    private final int limitPerMinute;
    private final Clock clock;

    @Autowired
    public InboundRateLimiter(Clock clock) {
        this(MESSAGES_PER_MINUTE, clock);
    }

    /** Only for the tests, which use a small limit. */
    InboundRateLimiter(int limitPerMinute, Clock clock) {
        this.limitPerMinute = limitPerMinute;
        this.clock = clock;
    }

    /** Records the message and answers whether it is within the limit. Over-limit messages are not counted. */
    public synchronized boolean allow(String waNumber) {
        long now = clock.millis();
        String key = PhoneNumbers.canonical(waNumber).orElse(waNumber);
        Deque<Long> recent = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!recent.isEmpty() && now - recent.peekFirst() >= WINDOW_MS) {
            recent.pollFirst();
        }
        if (recent.size() >= limitPerMinute) {
            return false;
        }
        recent.addLast(now);
        if (hits.size() > PRUNE_ABOVE) {
            hits.values().removeIf(times -> times.isEmpty() || now - times.peekLast() >= WINDOW_MS);
        }
        return true;
    }

    /** Forgets every count (tests). */
    public synchronized void reset() {
        hits.clear();
    }
}
