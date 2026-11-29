package github.angellarios.chatbotai.model;

/** RN-32: the steps of the conversation state machine. */
public enum ConversationStep {
    IDLE,
    /** RN-08: the WhatsApp profile had no name, so it is asked once. */
    AWAITING_NAME,
    SELECTING_SERVICE,
    SELECTING_DAY,
    SELECTING_SLOT,
    CONFIRMING,
    /** RN-35: the list of the customer's upcoming appointments is on screen. */
    MY_APPOINTMENTS,
    /** One appointment was chosen (its id is in {@code rescheduleAppointmentId}): move it, cancel it, or go back. */
    APPOINTMENT_ACTION,
    /** RN-35: "cancel this appointment?" is waiting for a yes or a no. */
    CANCEL_CONFIRMING
}
