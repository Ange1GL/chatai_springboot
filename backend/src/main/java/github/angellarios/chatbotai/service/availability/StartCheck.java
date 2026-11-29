package github.angellarios.chatbotai.service.availability;

import github.angellarios.chatbotai.model.ServiceEntity;

/** Result of asking "can this exact start time be booked?" (used before creating a hold). */
public sealed interface StartCheck {

    /** Bookable. Carries the service (internal: it has the duration) and the slot. */
    record Ok(ServiceEntity service, Slot slot) implements StartCheck {
    }

    /** Not a bookable time at all: outside hours, off the grid, in the break, too soon or too far. */
    record Invalid() implements StartCheck {
    }

    /** A valid time, but something already occupies it (or its buffer). */
    record Taken() implements StartCheck {
    }
}
