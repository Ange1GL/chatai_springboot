package github.angellarios.chatbotai.service.whatsapp;

import com.fasterxml.jackson.annotation.JsonInclude;
import github.angellarios.chatbotai.client.whatsapp.ListRow;
import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import java.util.List;

/** A message to send, as it travels through the queue. Use the factories. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OutboundMessage(Kind kind, String to, String body, String buttonLabel, List<ReplyButton> buttons, List<ListRow> rows) {

    public enum Kind {
        TEXT,
        BUTTONS,
        LIST
    }

    public static OutboundMessage text(String to, String body) {
        return new OutboundMessage(Kind.TEXT, to, body, null, null, null);
    }

    public static OutboundMessage buttons(String to, String body, List<ReplyButton> buttons) {
        return new OutboundMessage(Kind.BUTTONS, to, body, null, buttons, null);
    }

    public static OutboundMessage list(String to, String body, String buttonLabel, List<ListRow> rows) {
        return new OutboundMessage(Kind.LIST, to, body, buttonLabel, null, rows);
    }
}
