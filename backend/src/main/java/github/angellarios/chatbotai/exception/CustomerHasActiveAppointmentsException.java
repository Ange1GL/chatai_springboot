package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** The customer still has an appointment to attend: cancel it first, then their data can be removed. */
public class CustomerHasActiveAppointmentsException extends BusinessException {

    public CustomerHasActiveAppointmentsException() {
        super("CUSTOMER_HAS_ACTIVE_APPOINTMENTS", HttpStatus.CONFLICT, "The customer has an active appointment: cancel it first");
    }
}
