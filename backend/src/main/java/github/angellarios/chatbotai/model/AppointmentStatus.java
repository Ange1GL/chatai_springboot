package github.angellarios.chatbotai.model;

import java.util.Set;

/**
 * RN-21..22: HELD -> CONFIRMED | EXPIRED; CONFIRMED -> CANCELLED | COMPLETED | NO_SHOW.
 * Only HELD and CONFIRMED occupy the agenda.
 */
public enum AppointmentStatus {
    HELD,
    CONFIRMED,
    CANCELLED,
    COMPLETED,
    NO_SHOW,
    EXPIRED;

    /** Statuses that block the calendar (the same two the database constraint watches). */
    public static final Set<AppointmentStatus> OCCUPYING = Set.of(HELD, CONFIRMED);

    public boolean occupiesAgenda() {
        return OCCUPYING.contains(this);
    }
}
