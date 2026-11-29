package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RN-42, RN-51: the admin edits the shop's presentation; technical settings are SUPERADMIN only. */
class ShopSettingsApiTest extends ApiTestSupport {

    String admin;
    String superadmin;

    @BeforeEach
    void setUp() throws Exception {
        resetShop();
        createUser(UserRole.ADMIN, "owner@example.com");
        createUser(UserRole.SUPERADMIN, "boss@example.com");
        admin = bearer(login("owner@example.com").accessToken());
        superadmin = bearer(login("boss@example.com").accessToken());
    }

    @Test
    void startsWithTheDocumentedDefaults() throws Exception {
        mvc.perform(get("/admin/settings").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Barbería"))
                .andExpect(jsonPath("$.timeZone").value("America/Mexico_City"))
                .andExpect(jsonPath("$.slotGridMinutes").value(15))
                .andExpect(jsonPath("$.minLeadMinutes").value(60))
                .andExpect(jsonPath("$.maxWindowDays").value(30))
                .andExpect(jsonPath("$.bufferMinutes").value(0))
                .andExpect(jsonPath("$.holdMinutes").value(5))
                .andExpect(jsonPath("$.maxActiveAppointments").value(2))
                .andExpect(jsonPath("$.cancellationMinHours").value(2))
                .andExpect(jsonPath("$.blockedMessage").isNotEmpty());
    }

    @Test
    void noWhatsAppSettingIsEverReturned() throws Exception {
        // the WhatsApp values live in environment variables, not in the shop settings
        mvc.perform(get("/admin/settings").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("1234567890"))))
                .andExpect(content().string(not(containsString("wa"))));
    }

    @Test
    void theAdminEditsTheProfileAndTheChangeIsVisibleAtOnce() throws Exception {
        shopService.get(); // warm the cache
        mvc.perform(json(patch("/admin/settings/profile").header("Authorization", admin),
                "{\"name\":\"  Barbería El Güero \",\"blockedMessage\":\"Comunícate con nosotros.\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Barbería El Güero"))
                .andExpect(jsonPath("$.blockedMessage").value("Comunícate con nosotros."));
        assertThat(shopService.get().name()).isEqualTo("Barbería El Güero");
        // a superadmin can do it too
        mvc.perform(json(patch("/admin/settings/profile").header("Authorization", superadmin), "{\"name\":\"Otra\"}")).andExpect(status().isOk());
    }

    @Test
    void technicalSettingsAreForTheSuperadminOnly() throws Exception {
        String body = "{\"slotGridMinutes\":30,\"bufferMinutes\":5,\"holdMinutes\":10,\"timeZone\":\"America/Monterrey\"}";
        mvc.perform(json(patch("/admin/settings/technical").header("Authorization", admin), body)).andExpect(status().isForbidden());
        mvc.perform(json(patch("/admin/settings/technical"), body)).andExpect(status().isUnauthorized());
        assertThat(shopService.get().slotGridMinutes()).isEqualTo(15);

        mvc.perform(json(patch("/admin/settings/technical").header("Authorization", superadmin), body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.slotGridMinutes").value(30))
                .andExpect(jsonPath("$.bufferMinutes").value(5)).andExpect(jsonPath("$.holdMinutes").value(10))
                .andExpect(jsonPath("$.timeZone").value("America/Monterrey"));
        assertThat(shopService.get().holdMinutes()).isEqualTo(10);
    }

    @Test
    void refusesValuesOutsideTheRulesAndUnknownFields() throws Exception {
        String[] bad = {
                "{\"slotGridMinutes\":4}", "{\"slotGridMinutes\":61}", "{\"bufferMinutes\":11}", "{\"bufferMinutes\":-1}",
                "{\"minLeadMinutes\":1441}", "{\"maxWindowDays\":0}", "{\"maxWindowDays\":366}", "{\"holdMinutes\":0}",
                "{\"holdMinutes\":31}", "{\"maxActiveAppointments\":0}", "{\"cancellationMinHours\":73}",
                "{\"timeZone\":\"Mars/Olympus\"}", "{}", "{\"somethingElse\":\"x\"}","{\"slotGridMinutes\":\"15\"}"
        };
        for (String body : bad) {
            mvc.perform(json(patch("/admin/settings/technical").header("Authorization", superadmin), body)).andExpect(status().isBadRequest());
        }
        mvc.perform(json(patch("/admin/settings/profile").header("Authorization", admin), "{}")).andExpect(status().isBadRequest());
        mvc.perform(json(patch("/admin/settings/profile").header("Authorization", admin), "{\"name\":\"\"}")).andExpect(status().isBadRequest());
        mvc.perform(json(patch("/admin/settings/profile").header("Authorization", admin), "{\"timeZone\":\"UTC\"}")).andExpect(status().isBadRequest());
        assertThat(shopService.get().slotGridMinutes()).isEqualTo(15);
    }

    @Test
    void theSettingsAreCachedAndTheSecondReadCostsNoQuery() throws Exception {
        shopService.clearCache();
        assertThat(countStatements(() -> shopService.get())).isEqualTo(1);
        assertThat(countStatements(() -> shopService.get())).isZero();
    }

    @Test
    void aSecondShopRowIsImpossible() {
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("insert into shop_settings (shop_settings_id, name) values (2, 'Otra')"));
    }

    @Test
    void theEndpointsNeedALogin() throws Exception {
        mvc.perform(get("/admin/settings")).andExpect(status().isUnauthorized());
        mvc.perform(json(patch("/admin/settings/profile"), "{\"name\":\"x\"}")).andExpect(status().isUnauthorized());
    }
}
