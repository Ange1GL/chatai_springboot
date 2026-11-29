package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.AppointmentStatus;

/** One row of {@link AppointmentRepository#countByCustomerAndStatus}. */
public interface CustomerStatusCountRow {

    Long getCustomerId();

    AppointmentStatus getStatus();

    long getTotal();
}
