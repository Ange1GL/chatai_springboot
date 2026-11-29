package github.angellarios.chatbotai.service.availability;

import java.time.Instant;
import java.time.LocalTime;

/** A free start time. {@code time} is the local start in the shop time zone, for display. */
public record Slot(Instant startsAt, Instant endsAt, LocalTime time) {
}
