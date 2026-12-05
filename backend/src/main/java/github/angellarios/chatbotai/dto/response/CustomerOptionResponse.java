package github.angellarios.chatbotai.dto.response;

/** A customer in a picker (for example "new appointment"): no counts, no history. */
public record CustomerOptionResponse(Long id, String name, String phone) {
}
