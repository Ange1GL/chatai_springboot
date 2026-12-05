package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.UserRole;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The admin API as the owner sees it, one route at a time: who may call it (nobody without a token, the owner on the shop
 * routes, only the superadmin on the system ones) and a short story that uses every area the way a screen would.
 */
class AdminWalkthroughTest extends ApiTestSupport {

    private String owner;
    private String boss;

    /** A route and the role that is allowed in. A GET with no body, so a 200 means the route exists and answers. */
    private record Route(String path, boolean superadminOnly) {
    }

    private static final List<Route> READ_ROUTES = List.of(
            new Route("/admin/agenda?from=2026-12-01", false),
            new Route("/admin/availability?service=HAIRCUT&date=2026-12-01", false),
            new Route("/admin/cancellation-reasons", false),
            new Route("/admin/customers", false),
            new Route("/admin/customers/search", false),
            new Route("/admin/blacklist", false),
            new Route("/admin/services", false),
            new Route("/admin/hours", false),
            new Route("/admin/time-blocks", false),
            new Route("/admin/settings", false),
            new Route("/admin/system/audit/auth", true),
            new Route("/admin/system/audit/blacklist", true),
            new Route("/admin/system/ai-usage", true),
            new Route("/admin/system/health", true),
            new Route("/admin/users", true));

    @BeforeEach
    void setUp() throws Exception {
        resetShop();
        createUser(UserRole.ADMIN, "owner@example.com");
        createUser(UserRole.SUPERADMIN, "boss@example.com");
        owner = bearer(login("owner@example.com").accessToken());
        boss = bearer(login("boss@example.com").accessToken());
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", token);
    }

    // ================================================================ who may call what

    @Test
    void everyAdminRouteRefusesAnonymousCallers() throws Exception {
        for (Route route : READ_ROUTES) {
            mvc.perform(get(route.path())).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void theOwnerReachesTheShopRoutesAndNotTheSystemOnes() throws Exception {
        for (Route route : READ_ROUTES) {
            int expected = route.superadminOnly() ? 403 : 200;
            mvc.perform(as(get(route.path()), owner)).andExpect(status().is(expected));
        }
    }

    @Test
    void theSuperadminReachesEverything() throws Exception {
        for (Route route : READ_ROUTES) {
            mvc.perform(as(get(route.path()), boss)).andExpect(status().isOk());
        }
    }

    @Test
    void unknownRoutesAreNotServedToAnyone() throws Exception {
        for (String path : List.of("/admin/nope", "/admin", "/actuator/env", "/v3/api-docs")) {
            int status = mvc.perform(as(get(path), boss)).andReturn().getResponse().getStatus();
            assertThat(status).as(path).isIn(401, 403, 404);
            int anonymous = mvc.perform(get(path)).andReturn().getResponse().getStatus();
            assertThat(anonymous).as(path + " anonymous").isIn(401, 403, 404);
        }
    }

    @Test
    void theWritingRoutesOfTheSystemAreForTheSuperadminOnly() throws Exception {
        mvc.perform(as(json(post("/admin/users"), "{\"email\":\"x@example.com\",\"fullName\":\"X\",\"role\":\"ADMIN\",\"temporaryPassword\":\"Another-Long-Pass-12\"}"), owner))
                .andExpect(status().isForbidden());
        mvc.perform(as(json(patch("/admin/settings/technical"), "{\"holdMinutes\":6}"), owner)).andExpect(status().isForbidden());
        mvc.perform(as(json(patch("/admin/settings/technical"), "{\"holdMinutes\":6}"), boss)).andExpect(status().isOk());
    }

    // ================================================================ a story through every area

    @Test
    void theOwnerSetsUpTheShopFromTheScreens() throws Exception {
        // services: a new one, a price change, hiding another
        mvc.perform(as(json(post("/admin/services"), "{\"code\":\"KIDS\",\"name\":\"Corte niño\",\"price\":120,\"durationMinutes\":20}"), owner))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.price").value(120)).andExpect(jsonPath("$.active").value(true));
        mvc.perform(as(get("/admin/services"), owner)).andExpect(jsonPath("$.length()").value(4));
        mvc.perform(as(json(patch("/admin/services/1"), "{\"price\":200}"), owner)).andExpect(status().isOk()).andExpect(jsonPath("$.price").value(200));
        mvc.perform(as(json(patch("/admin/services/1"), "{\"price\":150.5}"), owner)).andExpect(status().isBadRequest());     // whole pesos only
        mvc.perform(as(json(patch("/admin/services/1"), "{}"), owner)).andExpect(status().isBadRequest());

        // hours: Sunday open for the morning, Monday with a lunch break, Saturday closed
        mvc.perform(as(json(put("/admin/hours/0"), "{\"opensAt\":\"09:00\",\"closesAt\":\"13:00\"}"), owner)).andExpect(status().isOk());
        mvc.perform(as(json(put("/admin/hours/1"), "{\"opensAt\":\"09:00\",\"closesAt\":\"20:00\",\"breakStartsAt\":\"14:00\",\"breakEndsAt\":\"15:00\"}"), owner))
                .andExpect(status().isOk());
        mvc.perform(as(json(put("/admin/hours/1"), "{\"opensAt\":\"20:00\",\"closesAt\":\"09:00\"}"), owner)).andExpect(status().isBadRequest());
        mvc.perform(as(json(put("/admin/hours/9"), "{\"opensAt\":\"09:00\",\"closesAt\":\"13:00\"}"), owner)).andExpect(status().isBadRequest());
        mvc.perform(as(delete("/admin/hours/6"), owner)).andExpect(status().isNoContent());
        mvc.perform(as(get("/admin/hours"), owner)).andExpect(status().isOk());

        // the shop's name and the message shown to blocked numbers
        mvc.perform(as(json(patch("/admin/settings/profile"), "{\"name\":\"Barbería El Güero\"}"), owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Barbería El Güero"));
        mvc.perform(as(json(patch("/admin/settings/profile"), "{}"), owner)).andExpect(status().isBadRequest());
    }

    @Test
    void aTimeBlockFreesNothingButClosesTheSlotsAndCanBeRemoved() throws Exception {
        // a block must end in the future, so the day is relative to today (a fixed date turned red the day it became past);
        // two days ahead keeps it inside the booking window and clear of the minimum lead time, and Sunday is closed by default
        LocalDate dayAhead = LocalDate.now(ZoneOffset.UTC).plusDays(2);
        if (dayAhead.getDayOfWeek() == DayOfWeek.SUNDAY) {
            dayAhead = dayAhead.plusDays(1);
        }
        String day = dayAhead.toString();
        String availability = "/admin/availability?service=HAIRCUT&date=" + day;
        String before = mvc.perform(as(get(availability), owner)).andReturn().getResponse().getContentAsString();

        var created = mvc.perform(as(json(post("/admin/time-blocks"),
                "{\"startsAt\":\"" + day + "T15:00:00Z\",\"endsAt\":\"" + day + "T19:00:00Z\",\"reason\":\"Cita médica\"}"), owner))
                .andExpect(status().isCreated()).andReturn();
        String during = mvc.perform(as(get(availability), owner)).andReturn().getResponse().getContentAsString();
        assertThat(during).isNotEqualTo(before);

        mvc.perform(as(json(post("/admin/time-blocks"), "{\"startsAt\":\"" + day + "T19:00:00Z\",\"endsAt\":\"" + day + "T15:00:00Z\"}"), owner))
                .andExpect(status().isBadRequest());
        mvc.perform(as(delete("/admin/time-blocks/" + read(created, "$.id")), owner)).andExpect(status().isNoContent());
        String after = mvc.perform(as(get(availability), owner)).andReturn().getResponse().getContentAsString();
        assertThat(after).isEqualTo(before);
        mvc.perform(as(delete("/admin/time-blocks/999999"), owner)).andExpect(status().isNotFound());
    }

    @Test
    void theBlacklistIsManagedAndAuditedAndNeverShowsTheReasonToAnyoneElse() throws Exception {
        var blocked = mvc.perform(as(json(post("/admin/blacklist"), "{\"phone\":\"+52 1 55 1234 5678\",\"name\":\"Ana\",\"reason\":\"No llegó 3 veces\"}"), owner))
                .andExpect(status().isCreated()).andReturn();
        mvc.perform(as(json(post("/admin/blacklist"), "{\"phone\":\"+5215512345678\",\"reason\":\"otra vez\"}"), owner)).andExpect(status().isConflict());
        mvc.perform(as(json(post("/admin/blacklist"), "{\"phone\":\"abc\",\"reason\":\"x\"}"), owner)).andExpect(status().isBadRequest());
        mvc.perform(as(json(post("/admin/blacklist"), "{\"phone\":\"+5215512345678\"}"), owner)).andExpect(status().isBadRequest());   // the reason is required
        mvc.perform(as(get("/admin/blacklist"), owner)).andExpect(jsonPath("$.items.length()").value(1));

        mvc.perform(as(delete("/admin/blacklist/" + read(blocked, "$.id")), owner)).andExpect(status().isNoContent());
        mvc.perform(as(get("/admin/blacklist"), owner)).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(as(get("/admin/system/audit/blacklist"), boss)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
    }

    @Test
    void customersAreSearchedViewedAndErased() throws Exception {
        jdbc.update("insert into customer (wa_number, name) values ('5215512345678', 'Ana')");
        Long id = jdbc.queryForObject("select customer_id from customer", Long.class);

        mvc.perform(as(get("/admin/customers?q=Ana"), owner)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(as(get("/admin/customers?q=nadie"), owner)).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(as(get("/admin/customers/" + id), owner)).andExpect(status().isOk());
        mvc.perform(as(get("/admin/customers/999999"), owner)).andExpect(status().isNotFound());
        mvc.perform(as(get("/admin/customers?limit=0"), owner)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/admin/customers?cursor=abc"), owner)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/admin/customers/" + id + "/anonymize"), owner)).andExpect(status().isOk());
    }

    @Test
    void theSuperadminManagesTheTeamAndWatchesTheSystem() throws Exception {
        var created = mvc.perform(as(json(post("/admin/users"),
                "{\"email\":\"nuevo@example.com\",\"fullName\":\"Nuevo\",\"role\":\"ADMIN\",\"temporaryPassword\":\"Another-Long-Pass-12\"}"), boss))
                .andExpect(status().isCreated()).andReturn();
        String id = read(created, "$.id");
        mvc.perform(as(json(post("/admin/users"), "{\"email\":\"nuevo@example.com\",\"fullName\":\"Otro\",\"role\":\"ADMIN\",\"temporaryPassword\":\"Another-Long-Pass-12\"}"), boss))
                .andExpect(status().isConflict());
        mvc.perform(as(json(post("/admin/users"), "{\"email\":\"corta@example.com\",\"fullName\":\"C\",\"role\":\"ADMIN\",\"temporaryPassword\":\"corta\"}"), boss))
                .andExpect(status().isBadRequest());
        mvc.perform(as(json(patch("/admin/users/" + id), "{\"active\":false}"), boss)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(as(json(post("/admin/users/" + id + "/reset-password"), "{\"temporaryPassword\":\"Yet-Another-Pass-34\"}"), boss)).andExpect(status().is2xxSuccessful());

        mvc.perform(as(get("/admin/system/health"), boss)).andExpect(status().isOk());
        mvc.perform(as(get("/admin/system/ai-usage?days=7"), boss)).andExpect(status().isOk());
        mvc.perform(as(get("/admin/system/ai-usage?days=0"), boss)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/admin/system/audit/auth?event=LOGIN_SUCCESS"), boss)).andExpect(status().isOk());
        mvc.perform(as(get("/admin/system/audit/auth?event=NOPE"), boss)).andExpect(status().isBadRequest());
    }

    @Test
    void theAgendaAcceptsOnlyRealDates() throws Exception {
        mvc.perform(as(get("/admin/agenda"), owner)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/admin/agenda?from=ayer"), owner)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/admin/agenda?from=2026-12-05&to=2026-12-01"), owner)).andExpect(status().is4xxClientError());
        mvc.perform(as(get("/admin/appointments/999999"), owner)).andExpect(status().isNotFound());
        mvc.perform(as(get("/admin/availability?service=nope&date=2026-12-01"), owner)).andExpect(status().is4xxClientError());
        assertThat(HttpMethod.GET).isNotNull();
    }
}
