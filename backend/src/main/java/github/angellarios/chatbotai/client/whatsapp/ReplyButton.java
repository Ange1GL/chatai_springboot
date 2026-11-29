package github.angellarios.chatbotai.client.whatsapp;

/** A reply button (max 3 per message, WhatsApp limit). {@code title}: max 20 characters. */
public record ReplyButton(String id, String title) {
}
