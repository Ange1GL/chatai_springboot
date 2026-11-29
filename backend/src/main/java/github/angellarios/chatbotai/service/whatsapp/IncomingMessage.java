package github.angellarios.chatbotai.service.whatsapp;

/**
 * What the conversation receives for every customer message.
 *
 * @param waMessageId WhatsApp's id for this message ({@code wamid...}): the idempotency key (RN-25)
 * @param from        the sender's number exactly as WhatsApp sent it. Replies go here. Never taken from the model (RN-07)
 * @param profileName the WhatsApp profile name, when present (RN-08)
 * @param sentAt      when the customer sent it (ISO instant)
 * @param kind        TEXT: free text in {@code text}. BUTTON / LIST: the customer tapped an interactive reply and
 *                    {@code replyId} is the id we gave it (RN-13). OTHER: image, audio, location... not understood.
 */
public record IncomingMessage(String waMessageId, String from, String profileName, String sentAt, Kind kind, String text, String replyId) {

    public enum Kind {
        TEXT,
        BUTTON,
        LIST,
        OTHER
    }
}
