package github.angellarios.chatbotai.mapper;

import github.angellarios.chatbotai.dto.response.ShopSettingsResponse;
import github.angellarios.chatbotai.model.ShopSettingsEntity;
import org.springframework.stereotype.Component;

@Component
public class ShopMapper {

    /** Never includes the WhatsApp credentials. */
    public ShopSettingsResponse toResponse(ShopSettingsEntity settings) {
        return new ShopSettingsResponse(
                settings.getName(),
                settings.getTimeZone(),
                settings.getSlotGridMinutes(),
                settings.getMinLeadMinutes(),
                settings.getMaxWindowDays(),
                settings.getBufferMinutes(),
                settings.getHoldMinutes(),
                settings.getMaxActiveAppointments(),
                settings.getCancellationMinHours(),
                settings.getBlockedMessage(),
                settings.getUpdatedAt());
    }
}
