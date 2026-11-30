package github.angellarios.chatbotai.service.whatsapp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Turns a webhook payload into normalized messages. Pure: no I/O. */
public final class WebhookParser {

    private WebhookParser() {
    }

    /**
     * @param messages messages for the configured WhatsApp number, normalized
     * @param skipped  messages skipped because they belong to another phone number id of the same Meta app
     */
    public record Parsed(List<IncomingMessage> messages, int skipped) {
    }

    /** {@code phoneNumberId} is the number this app is configured for; messages for any other number are skipped. */
    public static Parsed parse(WebhookPayload payload, String phoneNumberId, Instant now) {
        if (payload == null || !"whatsapp_business_account".equals(payload.object()) || payload.entry() == null) {
            return new Parsed(List.of(), 0);
        }
        List<IncomingMessage> messages = new ArrayList<>();
        int skipped = 0;
        for (WebhookPayload.Entry entry : payload.entry()) {
            for (WebhookPayload.Change change : orEmpty(entry == null ? null : entry.changes())) {
                if (change == null || !"messages".equals(change.field()) || change.value() == null) {
                    continue;
                }
                WebhookPayload.Value value = change.value();
                List<WebhookPayload.Message> raw = orEmpty(value.messages());
                String number = value.metadata() == null ? null : value.metadata().phoneNumberId();
                if (phoneNumberId != null && !phoneNumberId.equals(number)) {
                    skipped += raw.size();
                    continue;
                }
                for (WebhookPayload.Message message : raw) {
                    if (message == null || message.id() == null || message.id().isBlank() || message.from() == null || message.from().isBlank()) {
                        continue;
                    }
                    messages.add(normalize(message, profileName(value, message.from()), now));
                }
            }
        }
        return new Parsed(messages, skipped);
    }

    private static IncomingMessage normalize(WebhookPayload.Message raw, String profileName, Instant now) {
        String sentAt = sentAt(raw.timestamp(), now);
        String contextId = raw.context() == null ? null : raw.context().id();
        if ("text".equals(raw.type()) && raw.text() != null && raw.text().body() != null) {
            return new IncomingMessage(raw.id(), raw.from(), profileName, sentAt, IncomingMessage.Kind.TEXT, raw.text().body(), null,
                    raw.type(), contextId);
        }
        if ("interactive".equals(raw.type()) && raw.interactive() != null) {
            if (raw.interactive().buttonReply() != null) {
                return new IncomingMessage(raw.id(), raw.from(), profileName, sentAt, IncomingMessage.Kind.BUTTON,
                        raw.interactive().buttonReply().title(), raw.interactive().buttonReply().id(), raw.type(), contextId);
            }
            if (raw.interactive().listReply() != null) {
                return new IncomingMessage(raw.id(), raw.from(), profileName, sentAt, IncomingMessage.Kind.LIST,
                        raw.interactive().listReply().title(), raw.interactive().listReply().id(), raw.type(), contextId);
            }
        }
        return new IncomingMessage(raw.id(), raw.from(), profileName, sentAt, IncomingMessage.Kind.OTHER, null, null, raw.type(), contextId);
    }

    private static String profileName(WebhookPayload.Value value, String from) {
        for (WebhookPayload.Contact contact : orEmpty(value.contacts())) {
            if (contact != null && from.equals(contact.waId()) && contact.profile() != null && contact.profile().name() != null
                    && !contact.profile().name().isBlank()) {
                return contact.profile().name().trim();
            }
        }
        return null;
    }

    private static String sentAt(String timestamp, Instant now) {
        try {
            return timestamp == null ? now.toString() : Instant.ofEpochSecond(Long.parseLong(timestamp)).toString();
        } catch (NumberFormatException e) {
            return now.toString();
        }
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
