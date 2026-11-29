package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.request.UpdateShopProfileRequest;
import github.angellarios.chatbotai.dto.request.UpdateTechnicalSettingsRequest;
import github.angellarios.chatbotai.dto.response.ShopSettingsResponse;
import github.angellarios.chatbotai.service.ShopService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Who may call what is decided in SecurityConfig: the profile is ADMIN, the technical settings SUPERADMIN. */
@RestController
@RequestMapping("/admin/settings")
public class ShopController {

    private final ShopService shop;

    public ShopController(ShopService shop) {
        this.shop = shop;
    }

    @GetMapping
    public ShopSettingsResponse get() {
        return shop.get();
    }

    /** RN-42: the admin edits the shop name and the blocked-customer message. */
    @PatchMapping("/profile")
    public ShopSettingsResponse updateProfile(@Valid @RequestBody UpdateShopProfileRequest request) {
        return shop.updateProfile(request);
    }

    /** RN-51: grid, lead time, window, buffer, hold, limits and time zone are technical: SUPERADMIN only. */
    @PatchMapping("/technical")
    public ShopSettingsResponse updateTechnical(@Valid @RequestBody UpdateTechnicalSettingsRequest request) {
        return shop.updateTechnical(request);
    }
}
