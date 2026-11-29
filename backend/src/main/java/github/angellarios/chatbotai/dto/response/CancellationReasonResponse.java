package github.angellarios.chatbotai.dto.response;

/** One choice of the cancellation list: the code to send back and the Spanish text to show. */
public record CancellationReasonResponse(String code, String label) {
}
