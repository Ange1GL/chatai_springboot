package github.angellarios.chatbotai.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import github.angellarios.chatbotai.dto.request.UpdateShopProfileRequest;
import github.angellarios.chatbotai.dto.request.UpdateTechnicalSettingsRequest;
import github.angellarios.chatbotai.dto.response.ShopSettingsResponse;
import github.angellarios.chatbotai.mapper.ShopMapper;
import github.angellarios.chatbotai.model.ShopSettingsEntity;
import github.angellarios.chatbotai.repository.ShopSettingsRepository;
import java.time.Duration;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The single shop row: profile and configuration. Cached briefly in memory (no Redis). */
@Service
public class ShopService {

    private static final String KEY = "shop";

    private final ShopSettingsRepository repository;
    private final ShopMapper mapper;
    private final Cache<String, ShopSettingsResponse> cache = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(30)).maximumSize(1).build();

    public ShopService(ShopSettingsRepository repository, ShopMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public ShopSettingsResponse get() {
        ShopSettingsResponse cached = cache.getIfPresent(KEY);
        if (cached != null) {
            return cached;
        }
        ShopSettingsResponse fresh = mapper.toResponse(load());
        cache.put(KEY, fresh);
        return fresh;
    }

    /** Drops the cached settings (after changes made outside this service, such as the seed or a test). */
    public void clearCache() {
        cache.invalidateAll();
    }

    /** RN-42: the admin edits the shop name and the blocked-customer message. */
    @Transactional
    public ShopSettingsResponse updateProfile(UpdateShopProfileRequest request) {
        ShopSettingsEntity settings = load();
        if (request.name() != null) settings.setName(request.name().trim());
        if (request.blockedMessage() != null) settings.setBlockedMessage(request.blockedMessage().trim());
        return save(settings);
    }

    /** RN-51: grid, lead time, window, buffer, hold, limits and time zone are technical (SUPERADMIN). */
    @Transactional
    public ShopSettingsResponse updateTechnical(UpdateTechnicalSettingsRequest request) {
        ShopSettingsEntity settings = load();
        if (request.timeZone() != null) settings.setTimeZone(request.timeZone());
        if (request.slotGridMinutes() != null) settings.setSlotGridMinutes(request.slotGridMinutes().shortValue());
        if (request.minLeadMinutes() != null) settings.setMinLeadMinutes(request.minLeadMinutes());
        if (request.maxWindowDays() != null) settings.setMaxWindowDays(request.maxWindowDays().shortValue());
        if (request.bufferMinutes() != null) settings.setBufferMinutes(request.bufferMinutes().shortValue());
        if (request.holdMinutes() != null) settings.setHoldMinutes(request.holdMinutes().shortValue());
        if (request.maxActiveAppointments() != null) settings.setMaxActiveAppointments(request.maxActiveAppointments().shortValue());
        if (request.cancellationMinHours() != null) settings.setCancellationMinHours(request.cancellationMinHours().shortValue());
        return save(settings);
    }

    private ShopSettingsResponse save(ShopSettingsEntity settings) {
        ShopSettingsEntity saved = repository.saveAndFlush(settings);
        cache.invalidateAll();
        return mapper.toResponse(saved);
    }

    private ShopSettingsEntity load() {
        // The seed creates it; without it the app cannot work.
        return repository.findById(ShopSettingsEntity.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("Shop is not set up: run the shop seed"));
    }
}
