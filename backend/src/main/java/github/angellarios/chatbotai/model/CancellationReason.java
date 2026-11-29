package github.angellarios.chatbotai.model;

/** RN-56: the fixed list of reasons the shop picks when it cancels an appointment or marks a no-show. Internal only. */
public enum CancellationReason {
    CUSTOMER_LATE("El cliente llegó muy tarde"),
    /** Marks the appointment as NO_SHOW instead of CANCELLED. */
    CUSTOMER_NO_SHOW("El cliente no llegó"),
    PERSONAL("Detalle personal"),
    OTHER("Otro");

    private final String label;

    CancellationReason(String label) {
        this.label = label;
    }

    /** The text the admin screen shows for this reason. */
    public String label() {
        return label;
    }
}
