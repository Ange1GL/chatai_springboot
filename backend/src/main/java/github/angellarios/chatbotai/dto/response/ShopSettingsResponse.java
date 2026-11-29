package github.angellarios.chatbotai.dto.response;

import java.time.Instant;

/** Settings without the WhatsApp credentials, which are never sent to any client. */
public record ShopSettingsResponse(
        String name,
        String timeZone,
        int slotGridMinutes,
        int minLeadMinutes,
        int maxWindowDays,
        int bufferMinutes,
        int holdMinutes,
        int maxActiveAppointments,
        int cancellationMinHours,
        String blockedMessage,
        Instant updatedAt) {
}
