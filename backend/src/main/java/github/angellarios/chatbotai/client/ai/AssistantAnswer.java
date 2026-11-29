package github.angellarios.chatbotai.client.ai;

/** What the model said, and what it cost (RN-33). {@code text} may be empty when the model only used tools. */
public record AssistantAnswer(String text, int inputTokens, int outputTokens) {
}
