package github.angellarios.chatbotai.client.ai;

import java.util.List;

/**
 * One question to the model. {@code tools} are objects whose {@code @Tool} methods the model may call; they are built for
 * this one turn and already hold the customer, so the model can never name a phone number or another customer (RN-28).
 */
public record AssistantRequest(String system, List<HistoryLine> history, String userText, List<Object> tools) {

    /** A past message, already redacted. */
    public record HistoryLine(boolean fromCustomer, String text) {
    }
}
