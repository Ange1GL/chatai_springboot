package github.angellarios.chatbotai.client.whatsapp;

public class WhatsAppNotConfiguredException extends RuntimeException {

    public WhatsAppNotConfiguredException() {
        super("WhatsApp credentials are not configured");
    }
}
