package github.angellarios.chatbotai.service.availability;

import java.time.Instant;

/** Something that occupies the agenda. Only appointments get the buffer (RN-19); manual blocks do not. */
public record BusyInterval(Kind kind, Instant startsAt, Instant endsAt) {

    public enum Kind {
        APPOINTMENT,
        BLOCK
    }
}
