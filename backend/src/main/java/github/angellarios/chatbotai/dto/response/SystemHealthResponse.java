package github.angellarios.chatbotai.dto.response;

import java.util.Map;

/** For the superadmin: is everything alive. No secret is ever returned. */
public record SystemHealthResponse(boolean database, Map<String, Map<String, Long>> jobsByQueueAndStatus, boolean whatsappConfigured, boolean aiEnabled, String aiModel) {
}
