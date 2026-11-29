package github.angellarios.chatbotai.dto.response;

import java.time.Instant;

public record TimeBlockResponse(Long id, Instant startsAt, Instant endsAt, String reason) {
}
