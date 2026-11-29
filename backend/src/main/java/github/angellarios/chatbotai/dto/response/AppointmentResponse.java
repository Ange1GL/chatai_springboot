package github.angellarios.chatbotai.dto.response;

import java.time.Instant;

/**
 * An appointment as the admin sees it: price and duration as agreed when it was held (RN-04), the customer's name and
 * phone (the admin may need to call them). Duration is for the shop only, never for customers (RN-02).
 */
public record AppointmentResponse(
        Long id,
        String status,
        Instant startsAt,
        Instant endsAt,
        Instant expiresAt,
        String serviceCode,
        String serviceName,
        int price,
        String currency,
        int durationMinutes,
        Long customerId,
        String customerName,
        String customerPhone,
        String cancelReason,
        String cancelNote) {
}
