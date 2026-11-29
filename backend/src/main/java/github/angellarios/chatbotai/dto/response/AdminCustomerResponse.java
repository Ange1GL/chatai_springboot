package github.angellarios.chatbotai.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * A customer for the admin: appointments per status and whether the number is blocked. The blacklist reason is never
 * here (RN-40).
 */
public record AdminCustomerResponse(Long id, String name, String phone, boolean blocked, Map<String, Long> appointmentCounts, Instant createdAt,
                                    List<AppointmentResponse> recentAppointments) {

    /** The list item: no appointment details. */
    public static AdminCustomerResponse summary(Long id, String name, String phone, boolean blocked, Map<String, Long> counts, Instant createdAt) {
        return new AdminCustomerResponse(id, name, phone, blocked, counts, createdAt, null);
    }
}
