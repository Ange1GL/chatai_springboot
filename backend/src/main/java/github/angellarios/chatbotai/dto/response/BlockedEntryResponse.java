package github.angellarios.chatbotai.dto.response;

import java.time.Instant;

/** What the admin sees. The reason is internal: it is never sent to the customer (RN-39). */
public record BlockedEntryResponse(Long id, String phone, String name, String reason, Long customerId, Instant createdAt) {
}
