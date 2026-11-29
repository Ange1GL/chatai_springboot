package github.angellarios.chatbotai.dto.response;

import java.time.Instant;
import java.util.Map;

/** One audited event (RN-45, RN-52), from the login log or the blacklist log. Never contains a password or a token. */
public record AuditEntryResponse(Long id, String event, Long userId, Long actorUserId, String subject, String ip, Map<String, Object> details, Instant createdAt) {
}
