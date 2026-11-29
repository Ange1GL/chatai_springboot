package github.angellarios.chatbotai.repository;

import java.time.Instant;

/** One row of {@link AppointmentRepository#findBusy}: an appointment or a manual block. */
public interface BusyRow {

    /** {@code APPOINTMENT} or {@code BLOCK}. */
    String getKind();

    Instant getStartsAt();

    Instant getEndsAt();
}
