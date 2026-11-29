package github.angellarios.chatbotai.dto.response;

import java.time.Instant;
import java.util.List;

/**
 * A new manual block, plus the appointments (confirmed, or held and not expired) that overlap it. The block is created
 * anyway: the admin decides whether to cancel them.
 */
public record CreatedTimeBlockResponse(Long id, Instant startsAt, Instant endsAt, String reason, List<AppointmentResponse> affectedAppointments) {
}
