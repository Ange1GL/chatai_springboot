package github.angellarios.chatbotai.mapper;

import github.angellarios.chatbotai.dto.response.AppointmentResponse;
import github.angellarios.chatbotai.model.AppointmentEntity;
import org.springframework.stereotype.Component;

/** Entity to response for the admin. The customer and service must already be loaded (join fetch), inside the transaction. */
@Component
public class AppointmentMapper {

    public AppointmentResponse toResponse(AppointmentEntity a) {
        return new AppointmentResponse(
                a.getId(),
                a.getStatus().name(),
                a.getStartsAt(),
                a.getEndsAt(),
                a.getExpiresAt(),
                a.getService().getCode(),
                a.getService().getName(),
                a.getPriceSnapshot(),          // as agreed when it was held (RN-04), not today's catalog
                a.getCurrencySnapshot(),
                a.getDurationMinutesSnapshot(),
                a.getCustomerId(),
                a.getCustomerNameSnapshot(),
                a.getCustomer().getWaNumber(),
                a.getCancelReason() == null ? null : a.getCancelReason().name(),
                a.getCancelNote());
    }
}
