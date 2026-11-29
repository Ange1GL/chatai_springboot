package github.angellarios.chatbotai.client.whatsapp;

/** The API said no. The message never contains the access token. */
public class WhatsAppApiException extends RuntimeException {

    private final int status;

    public WhatsAppApiException(int status, String detail) {
        super("WhatsApp API error " + status + ": " + detail);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
