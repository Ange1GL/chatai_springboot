package github.angellarios.chatbotai.client.whatsapp;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A row of a list message (max 10 rows in total). {@code title}: max 24 characters; {@code description}: max 72. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ListRow(String id, String title, String description) {

    public ListRow(String id, String title) {
        this(id, title, null);
    }
}
