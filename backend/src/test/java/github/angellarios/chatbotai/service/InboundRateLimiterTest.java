package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class InboundRateLimiterTest {

    /** A clock the test moves by hand. */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-27T12:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }
    }

    final MutableClock clock = new MutableClock();
    final InboundRateLimiter limiter = new InboundRateLimiter(3, clock);

    @Test
    void allowsTheLimitPerMinuteAndDropsTheRest() {
        assertThat(limiter.allow("5215512345678")).isTrue();
        assertThat(limiter.allow("5215512345678")).isTrue();
        assertThat(limiter.allow("5215512345678")).isTrue();
        assertThat(limiter.allow("5215512345678")).isFalse();
        assertThat(limiter.allow("5215512345678")).isFalse();
    }

    @Test
    void theWindowSlidesSoOldMessagesStopCounting() {
        for (int i = 0; i < 3; i++) {
            limiter.allow("5215512345678");
            clock.advance(Duration.ofSeconds(15));
        }
        assertThat(limiter.allow("5215512345678")).isFalse();          // 45 s after the first
        clock.advance(Duration.ofSeconds(16));                         // 61 s after the first: it left the window
        assertThat(limiter.allow("5215512345678")).isTrue();
    }

    @Test
    void droppedMessagesDoNotExtendTheBlock() {
        for (int i = 0; i < 3; i++) {
            limiter.allow("5215512345678");
        }
        for (int i = 0; i < 50; i++) {
            assertThat(limiter.allow("5215512345678")).isFalse();
        }
        clock.advance(Duration.ofSeconds(61));
        assertThat(limiter.allow("5215512345678")).isTrue();
    }

    @Test
    void eachNumberHasItsOwnCountAndTheTwoFormsOfAMexicanNumberAreOne() {
        for (int i = 0; i < 3; i++) {
            limiter.allow("5215512345678");
        }
        assertThat(limiter.allow("525512345678")).isFalse();           // the same line without the mobile marker
        assertThat(limiter.allow("5215598765432")).isTrue();           // another person
    }

    @Test
    void resetForgetsEveryCount() {
        for (int i = 0; i < 3; i++) {
            limiter.allow("5215512345678");
        }
        limiter.reset();
        assertThat(limiter.allow("5215512345678")).isTrue();
    }
}
