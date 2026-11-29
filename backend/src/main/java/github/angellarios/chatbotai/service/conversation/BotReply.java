package github.angellarios.chatbotai.service.conversation;

import github.angellarios.chatbotai.client.whatsapp.ListRow;
import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import github.angellarios.chatbotai.service.whatsapp.OutboundMessage;
import java.util.List;

/** What the bot says in one turn. It becomes an {@link OutboundMessage} addressed to the customer's number. */
public record BotReply(Kind kind, String body, String buttonLabel, List<ReplyButton> buttons, List<ListRow> rows) {

    public enum Kind {
        TEXT,
        BUTTONS,
        LIST
    }

    public static BotReply text(String body) {
        return new BotReply(Kind.TEXT, body, null, null, null);
    }

    public static BotReply buttons(String body, List<ReplyButton> buttons) {
        return new BotReply(Kind.BUTTONS, body, null, buttons, null);
    }

    public static BotReply list(String body, String buttonLabel, List<ListRow> rows) {
        return new BotReply(Kind.LIST, body, buttonLabel, null, rows);
    }

    /** The same message with a sentence in front ("Ese horario ya no está disponible..."). */
    public BotReply withPrefix(String prefix) {
        return new BotReply(kind, prefix + "\n\n" + body, buttonLabel, buttons, rows);
    }

    public OutboundMessage toOutbound(String to) {
        return switch (kind) {
            case TEXT -> OutboundMessage.text(to, body);
            case BUTTONS -> OutboundMessage.buttons(to, body, buttons);
            case LIST -> OutboundMessage.list(to, body, buttonLabel, rows);
        };
    }
}
