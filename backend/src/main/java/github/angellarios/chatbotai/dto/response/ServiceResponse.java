package github.angellarios.chatbotai.dto.response;

import java.time.Instant;

/** What the admin sees: everything, including the internal duration. */
public record ServiceResponse(
        Long id,
        String code,
        String name,
        int priceCents,
        String currency,
        int durationMinutes,
        boolean active,
        Instant createdAt) {
}
