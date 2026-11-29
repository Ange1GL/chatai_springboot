package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.ServiceEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.repository.ServiceRepository;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** RN-01..05: the catalog. Customers see name and price only; the admin manages the rest. */
class CatalogApiTest extends ApiTestSupport {

    @Autowired
    ServiceRepository serviceRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    AppointmentRepository appointmentRepository;

    String admin;

    @BeforeEach
    void setUp() throws Exception {
        resetShop();
        createUser(UserRole.ADMIN, "owner@example.com");
        admin = bearer(login("owner@example.com").accessToken());
    }

    private Long idOf(String code) {
        return serviceRepository.findAll().stream().filter(s -> s.getCode().equals(code)).findFirst().orElseThrow().getId();
    }

    @Test
    void theSeedCreatesThreeServicesWithPricesInCentsAndNeverOverwritesEdits() {
        List<ServiceEntity> services = serviceRepository.findAllByOrderByIdAsc();
        assertThat(services).extracting(ServiceEntity::getCode).containsExactly("HAIRCUT", "BEARD", "COMBO");
        assertThat(services).extracting(ServiceEntity::getPrice).containsExactly(150, 100, 220);
        assertThat(services).extracting(ServiceEntity::getDurationMinutes).containsExactly((short) 30, (short) 20, (short) 45);
        assertThat(services).extracting(ServiceEntity::getCurrency).containsOnly("MXN");

        ServiceEntity haircut = services.getFirst();
        haircut.setPrice(18_000);
        serviceRepository.saveAndFlush(haircut);
        var again = shopSeeder.seed("Otra");
        assertThat(again.servicesCreated()).isZero();
        assertThat(serviceRepository.findById(haircut.getId()).orElseThrow().getPrice()).isEqualTo(18_000);
    }

    // ---------------------------------------------------------------- what customers see (RN-01, RN-05)

    @Test
    void customersGetNameAndPriceOnlyNeverTheDuration() {
        List<CatalogItemResponse> items = catalogService.listForCustomers();
        assertThat(items).extracting(CatalogItemResponse::code).containsExactly("HAIRCUT", "BEARD", "COMBO");
        assertThat(items.getFirst()).isEqualTo(new CatalogItemResponse("HAIRCUT", "Corte de cabello", 150, "MXN"));
        // the type itself has no duration, so it cannot leak from this path
        assertThat(Arrays.stream(CatalogItemResponse.class.getRecordComponents()).map(c -> c.getName()))
                .containsExactly("code", "name", "price", "currency");
    }

    @Test
    void aDisabledServiceDisappearsFromTheCustomerCatalogAtOnce() throws Exception {
        assertThat(catalogService.listForCustomers()).hasSize(3); // warms the cache
        mvc.perform(json(patch("/admin/services/" + idOf("BEARD")).header("Authorization", admin), "{\"active\":false}")).andExpect(status().isOk());
        assertThat(catalogService.listForCustomers()).extracting(CatalogItemResponse::code).containsExactly("HAIRCUT", "COMBO");
        assertThat(catalogService.findActiveByCode("BEARD")).isEmpty();
        // the admin still sees it, with its duration
        mvc.perform(get("/admin/services").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[1].active").value(false))
                .andExpect(jsonPath("$[1].durationMinutes").value(20));
    }

    @Test
    void theCustomerCatalogIsServedFromMemoryAfterTheFirstRead() throws Exception {
        catalogService.clearCache();
        assertThat(countStatements(() -> catalogService.listForCustomers())).isEqualTo(1);
        assertThat(countStatements(() -> catalogService.listForCustomers())).isZero();
    }

    // ---------------------------------------------------------------- admin endpoints

    @Test
    void createsAServiceWithMexicanPesosByDefault() throws Exception {
        mvc.perform(json(post("/admin/services").header("Authorization", admin),
                "{\"code\":\"KIDS_CUT\",\"name\":\"Corte infantil\",\"price\":12000,\"durationMinutes\":25}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("KIDS_CUT")).andExpect(jsonPath("$.currency").value("MXN"))
                .andExpect(jsonPath("$.price").value(12000)).andExpect(jsonPath("$.active").value(true));
        assertThat(catalogService.listForCustomers()).extracting(CatalogItemResponse::code).contains("KIDS_CUT");
    }

    @Test
    void refusesDuplicateCodesAndBadValues() throws Exception {
        String auth = admin;
        mvc.perform(json(post("/admin/services").header("Authorization", auth),
                "{\"code\":\"HAIRCUT\",\"name\":\"Otra\",\"price\":100,\"durationMinutes\":30}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SERVICE_CODE_TAKEN"));
        String[] bad = {
                "{\"code\":\"lower\",\"name\":\"X\",\"price\":100,\"durationMinutes\":30}",         // code must be upper case
                "{\"code\":\"NEG\",\"name\":\"X\",\"price\":-1,\"durationMinutes\":30}",             // negative price
                "{\"code\":\"NEG\",\"name\":\"X\",\"price\":100001,\"durationMinutes\":30}",             // above the maximum price
                "{\"code\":\"FLOAT\",\"name\":\"X\",\"price\":12.5,\"durationMinutes\":30}",         // never a decimal (RN-03)
                "{\"code\":\"STR\",\"name\":\"X\",\"price\":\"150\",\"durationMinutes\":30}",        // not a string
                "{\"code\":\"SHORT\",\"name\":\"X\",\"price\":100,\"durationMinutes\":2}",           // duration below 5
                "{\"code\":\"LONG\",\"name\":\"X\",\"price\":100,\"durationMinutes\":500}",          // duration above 480
                "{\"code\":\"CUR\",\"name\":\"X\",\"price\":100,\"currency\":\"peso\",\"durationMinutes\":30}",
                "{\"code\":\"NONAME\",\"price\":100,\"durationMinutes\":30}",
                "{\"code\":\"EXTRA\",\"name\":\"X\",\"price\":100,\"durationMinutes\":30,\"isAdmin\":true}"
        };
        for (String body : bad) {
            mvc.perform(json(post("/admin/services").header("Authorization", auth), body)).andExpect(status().isBadRequest());
        }
        assertThat(serviceRepository.count()).isEqualTo(3);
    }

    @Test
    void updatesPriceAndDurationButNeverTheCode() throws Exception {
        Long id = idOf("HAIRCUT");
        mvc.perform(json(patch("/admin/services/" + id).header("Authorization", admin), "{\"price\":17500,\"durationMinutes\":35,\"name\":\"Corte clásico\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(17500))
                .andExpect(jsonPath("$.durationMinutes").value(35)).andExpect(jsonPath("$.code").value("HAIRCUT"));
        mvc.perform(json(patch("/admin/services/" + id).header("Authorization", admin), "{\"code\":\"OTHER\"}")).andExpect(status().isBadRequest());
        mvc.perform(json(patch("/admin/services/" + id).header("Authorization", admin), "{}")).andExpect(status().isBadRequest());
        mvc.perform(json(patch("/admin/services/999999").header("Authorization", admin), "{\"price\":1}")).andExpect(status().isNotFound());
        assertThat(catalogService.listForCustomers().getFirst().price()).isEqualTo(17_500);
    }

    @Test
    void changingAPriceNeverRewritesExistingAppointments() throws Exception {
        CustomerEntity customer = new CustomerEntity();
        customer.setWaNumber("5215512345678");
        customer = customerRepository.saveAndFlush(customer);
        ServiceEntity haircut = serviceRepository.findById(idOf("HAIRCUT")).orElseThrow();
        AppointmentEntity booked = new AppointmentEntity();
        booked.setCustomerId(customer.getId());
        booked.setServiceId(haircut.getId());
        booked.setStatus(AppointmentStatus.CONFIRMED);
        booked.setStartsAt(Instant.parse("2031-03-04T16:00:00Z"));
        booked.setEndsAt(Instant.parse("2031-03-04T16:30:00Z"));
        booked.setPriceSnapshot(haircut.getPrice());
        booked.setDurationMinutesSnapshot(haircut.getDurationMinutes());
        booked.setCustomerNameSnapshot("Ana");
        booked = appointmentRepository.saveAndFlush(booked);

        mvc.perform(json(patch("/admin/services/" + haircut.getId()).header("Authorization", admin), "{\"price\":99000,\"durationMinutes\":60}"))
                .andExpect(status().isOk());

        AppointmentEntity after = appointmentRepository.findById(booked.getId()).orElseThrow();
        assertThat(after.getPriceSnapshot()).isEqualTo(150);       // RN-04: what was agreed
        assertThat(after.getDurationMinutesSnapshot()).isEqualTo((short) 30);
    }

    @Test
    void theCatalogEndpointsNeedALogin() throws Exception {
        mvc.perform(get("/admin/services")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/admin/services"), "{}")).andExpect(status().isUnauthorized());
        mvc.perform(json(patch("/admin/services/1"), "{}")).andExpect(status().isUnauthorized());
    }
}

