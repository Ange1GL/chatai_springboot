package github.angellarios.chatbotai.service.queue;

/** Queue names. */
public final class Queues {

    /** A customer message waiting for the conversation. */
    public static final String WHATSAPP_INCOMING = "whatsapp-incoming";
    /** A reply waiting to be sent. Sends are retried on their own, so a flaky network never re-runs a conversation step. */
    public static final String WHATSAPP_SEND = "whatsapp-send";

    private Queues() {
    }
}
