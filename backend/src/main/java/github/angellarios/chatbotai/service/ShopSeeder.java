package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.repository.BusinessHoursRepository;
import github.angellarios.chatbotai.repository.ServiceRepository;
import github.angellarios.chatbotai.repository.ShopSettingsRepository;
import java.time.LocalTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starting data for the shop (RN-02). Idempotent: it never overwrites what the admin changed.
 *
 * <p>The prices are EXAMPLES so the app works out of the box; the business sets the real ones with
 * {@code PATCH /admin/services/{id}} (RN-02). Durations follow section 10 of the business rules and the hours
 * are the example Monday to Saturday 10:00-20:00 (Sunday closed).
 */
@Service
public class ShopSeeder {

    public record Result(boolean settingsCreated, int servicesCreated, int hoursCreated) {
    }

    private final ShopSettingsRepository settings;
    private final ServiceRepository services;
    private final BusinessHoursRepository hours;

    public ShopSeeder(ShopSettingsRepository settings, ServiceRepository services, BusinessHoursRepository hours) {
        this.settings = settings;
        this.services = services;
        this.hours = hours;
    }

    @Transactional
    public Result seed(String shopName) {
        boolean settingsCreated = settings.insertIfMissing(shopName) > 0;
        int servicesCreated = services.insertIfMissing("HAIRCUT", "Corte de cabello", 15_000, (short) 30)
                + services.insertIfMissing("BEARD", "Arreglo de barba", 10_000, (short) 20)
                + services.insertIfMissing("COMBO", "Corte + barba", 22_000, (short) 45);
        int hoursCreated = 0;
        for (short weekday = 1; weekday <= 6; weekday++) { // 0 = Sunday stays closed
            hoursCreated += hours.insertIfMissing(weekday, LocalTime.of(10, 0), LocalTime.of(20, 0));
        }
        return new Result(settingsCreated, servicesCreated, hoursCreated);
    }
}
