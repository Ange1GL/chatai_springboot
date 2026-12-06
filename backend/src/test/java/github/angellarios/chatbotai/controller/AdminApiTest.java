package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.service.AvailabilityService;
import github.angellarios.chatbotai.service.BookingService;
import github.angellarios.chatbotai.service.ConversationFlowTest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

/**
 * RN-51: the owner's agenda, appointment actions and customer list (ADMIN, and SUPERADMIN who inherits), and the
 * SUPERADMIN-only audit, AI usage and health. Time is controlled: Friday 06:00 in Mexico City, appointments on Monday.
 */
@Import(ConversationFlowTest.TestClockConfig.class)
class AdminApiTest extends ApiTestSupport {

    static final LocalDate MONDAY = LocalDate.parse("2026-11-30");
    static final LocalDate SUNDAY = LocalDate.parse("2026-11-29");

    @Autowired
    BookingService booking;
    @Autowired
    AvailabilityService availability;
    @Autowired
    CustomerRepository customers;
    @Autowired
    ConversationFlowTest.MutableClock clock;
    @Autowired
    JsonMapper json;

    String admin;
    String boss;

    @BeforeEach
    void setUp() throws Exception {
        resetShop();
        jdbc.execute("truncate table blocked_customer, processed_message, job restart identity cascade");
        // the tokens are issued with the test clock but checked against the real one: log in at the real time first
        clock.now = Instant.now();
        createUser(UserRole.ADMIN, "owner@example.com");
        createUser(UserRole.SUPERADMIN, "boss@example.com");
        admin = bearer(login("owner@example.com").accessToken());
        boss = bearer(login("boss@example.com").accessToken());
        clock.now = ConversationFlowTest.START;
    }

    // ---------------------------------------------------------------- helpers

    CustomerEntity customer(String number, String name) {
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber(number);
        c.setName(name);
        return customers.saveAndFlush(c);
    }

    /** A CONFIRMED haircut for {@code who} at the {@code index}-th free slot of {@code day}. */
    Long confirmed(CustomerEntity who, LocalDate day, int index) {
        Instant start = availability.getSlots("HAIRCUT", day, ConversationFlowTest.START).get(index).startsAt();
        Long id = booking.createHold(who.getId(), "HAIRCUT", start, null, ConversationFlowTest.START).getId();
        booking.confirm(id, who.getId(), ConversationFlowTest.START);
        return id;
    }

    Instant startOf(Long appointmentId) {
        return jdbc.queryForObject("select starts_at from appointment where appointment_id = ?", java.sql.Timestamp.class, appointmentId).toInstant();
    }

    String statusOf(Long appointmentId) {
        return jdbc.queryForObject("select status from appointment where appointment_id = ?", String.class, appointmentId);
    }

    MvcResult getAs(String token, String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", token)).andReturn();
    }

    // ---------------------------------------------------------------- agenda

    @Test
    void aDayShowsHoursAppointmentsWithTheAgreedPriceAndDurationAndTheCustomersPhone() throws Exception {
        Long id = confirmed(customer("5215512345678", "Ana López"), MONDAY, 0);

        mvc.perform(get("/admin/agenda?from=2026-11-30").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeZone").value("America/Mexico_City"))
                .andExpect(jsonPath("$.days.length()").value(1))
                .andExpect(jsonPath("$.days[0].date").value("2026-11-30"))
                .andExpect(jsonPath("$.days[0].hours.opensAt").isNotEmpty())
                .andExpect(jsonPath("$.days[0].appointments.length()").value(1))
                .andExpect(jsonPath("$.days[0].appointments[0].id").value(id))
                .andExpect(jsonPath("$.days[0].appointments[0].serviceName").value("Corte de cabello"))
                .andExpect(jsonPath("$.days[0].appointments[0].price").value(150))
                .andExpect(jsonPath("$.days[0].appointments[0].durationMinutes").isNumber())
                .andExpect(jsonPath("$.days[0].appointments[0].customerName").value("Ana López"))
                .andExpect(jsonPath("$.days[0].appointments[0].customerPhone").value("5215512345678"))
                .andExpect(jsonPath("$.days[0].counts.CONFIRMED").value(1));
    }

    @Test
    void aClosedDayHasNoHoursAndAWeekHasSevenDays() throws Exception {
        mvc.perform(get("/admin/agenda?from=2026-11-29&to=2026-12-05").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(7))
                .andExpect(jsonPath("$.days[0].date").value("2026-11-29"))
                .andExpect(jsonPath("$.days[0].hours").doesNotExist())            // Sunday: closed
                .andExpect(jsonPath("$.days[1].hours.opensAt").isNotEmpty());
    }

    @Test
    void theRangeIsValidated() throws Exception {
        mvc.perform(get("/admin/agenda?from=2026-11-30&to=2026-11-29").header("Authorization", admin)).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/agenda?from=2026-11-01&to=2026-12-02").header("Authorization", admin)).andExpect(status().isBadRequest());   // 32 days
        mvc.perform(get("/admin/agenda?from=2026-11-01&to=2026-12-01").header("Authorization", admin)).andExpect(status().isOk());             // 31 days
        mvc.perform(get("/admin/agenda").header("Authorization", admin)).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/agenda?from=tomorrow").header("Authorization", admin)).andExpect(status().isBadRequest());
    }

    @Test
    void cancelledExpiredAndStaleHoldsAreHiddenUnlessAsked() throws Exception {
        CustomerEntity ana = customer("5215512345678", "Ana");
        Long kept = confirmed(ana, MONDAY, 0);
        Long cancelled = confirmed(ana, MONDAY, 4);
        booking.cancel(cancelled, null, ConversationFlowTest.START);
        Instant heldStart = availability.getSlots("HAIRCUT", MONDAY, ConversationFlowTest.START).get(8).startsAt();
        Long held = booking.createHold(customer("5215598765432", "Luis").getId(), "HAIRCUT", heldStart, null, ConversationFlowTest.START).getId();

        List<Integer> ids = json.readValue(getAs(admin, "/admin/agenda?from=2026-11-30").getResponse().getContentAsString(), tools.jackson.databind.JsonNode.class)
                .at("/days/0/appointments").valueStream().map(n -> n.get("id").asInt()).toList();
        assertThat(ids).containsExactlyInAnyOrder(kept.intValue(), held.intValue());          // the hold is still within its 5 minutes

        mvc.perform(get("/admin/agenda?from=2026-11-30&includeInactive=true").header("Authorization", admin))
                .andExpect(jsonPath("$.days[0].appointments.length()").value(3))
                .andExpect(jsonPath("$.days[0].counts.CANCELLED").value(1));

        clock.now = ConversationFlowTest.START.plusSeconds(3600);                                // the hold ran out
        mvc.perform(get("/admin/agenda?from=2026-11-30").header("Authorization", admin))
                .andExpect(jsonPath("$.days[0].appointments.length()").value(1));
    }

    @Test
    void theAgendaCostsAtMostThreeQueriesHoweverManyDaysAndAppointments() throws Exception {
        for (int i = 0; i < 6; i++) {
            confirmed(customer("5215510000000" + i, "Cliente " + i), MONDAY, i * 2);
        }
        getAs(admin, "/admin/agenda?from=2026-11-30");                                          // warm the shop-settings cache
        long week = countStatements(() -> getAs(admin, "/admin/agenda?from=2026-11-30&to=2026-12-06"));
        long month = countStatements(() -> getAs(admin, "/admin/agenda?from=2026-11-01&to=2026-12-01"));
        // hours + appointments + blocks, plus the one lookup of the logged-in user that every authenticated request does
        assertThat(month).isEqualTo(week).isLessThanOrEqualTo(4);
    }

    // ---------------------------------------------------------------- the shop books for a customer

    String bookingBody(String phone, String name, Instant startsAt) {
        return "{\"phone\":\"" + phone + "\",\"name\":\"" + name + "\",\"serviceCode\":\"HAIRCUT\",\"startsAt\":\"" + startsAt + "\"}";
    }

    Instant freeSlot(int index) {
        return availability.getSlots("HAIRCUT", MONDAY, ConversationFlowTest.START).get(index).startsAt();
    }

    @Test
    void theShopBooksForANewCustomerTypedInAnyPhoneFormatAndTheAppointmentIsConfirmed() throws Exception {
        Instant start = freeSlot(0);

        mvc.perform(json(post("/admin/appointments").header("Authorization", admin), bookingBody("+52 (55) 1234-5678", "Ana López", start)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.customerName").value("Ana López"))
                .andExpect(jsonPath("$.customerPhone").value("+525512345678"))
                .andExpect(jsonPath("$.serviceCode").value("HAIRCUT"))
                .andExpect(jsonPath("$.price").value(150));

        assertThat(customers.count()).isEqualTo(1);
        mvc.perform(get("/admin/agenda?from=2026-11-30").header("Authorization", admin)).andExpect(jsonPath("$.days[0].counts.CONFIRMED").value(1));
    }

    @Test
    void theSameCustomerIsFoundByAnyFormOfTheirNumberInsteadOfDuplicated() throws Exception {
        customer("5215512345678", "Ana");                                                       // stored the way WhatsApp sends it (521 + 10 digits)

        mvc.perform(json(post("/admin/appointments").header("Authorization", admin), bookingBody("55 1234 5678", "Ana", freeSlot(0)).replace("55 1234 5678", "+52 55 1234 5678")))
                .andExpect(status().isCreated());

        assertThat(customers.count()).isEqualTo(1);
    }

    @Test
    void aTakenTimeIsAConflictAndNothingIsBooked() throws Exception {
        Instant start = freeSlot(0);
        mvc.perform(json(post("/admin/appointments").header("Authorization", admin), bookingBody("+5215512345678", "Ana", start))).andExpect(status().isCreated());

        mvc.perform(json(post("/admin/appointments").header("Authorization", admin), bookingBody("+5215598765432", "Luis", start)))
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("select count(*) from appointment", Long.class)).isEqualTo(1);
    }

    @Test
    void aTimeThatIsNotARealSlotIsRefused() throws Exception {
        Instant offGrid = freeSlot(0).plusSeconds(7 * 60);

        mvc.perform(json(post("/admin/appointments").header("Authorization", admin), bookingBody("+5215512345678", "Ana", offGrid)))
                .andExpect(status().is4xxClientError());

        assertThat(jdbc.queryForObject("select count(*) from appointment", Long.class)).isZero();
    }

    @Test
    void aBlockedNumberCannotBeBookedByTheShopEither() throws Exception {
        mvc.perform(post("/admin/blacklist").header("Authorization", admin).contentType("application/json")
                .content("{\"phone\":\"+5215512345678\",\"reason\":\"interno\"}")).andExpect(status().isCreated());

        mvc.perform(json(post("/admin/appointments").header("Authorization", admin), bookingBody("+5215512345678", "Ana", freeSlot(0))))
                .andExpect(status().isForbidden());
    }

    @Test
    void theBookingIsValidatedAndNeedsALogin() throws Exception {
        Instant start = freeSlot(0);
        for (String body : List.of("{}", bookingBody("abc", "Ana", start), bookingBody("123", "Ana", start), bookingBody("55 1234 5678", "Ana", start), bookingBody("+5215512345678", "", start),
                "{\"phone\":\"+5215512345678\",\"name\":\"Ana\",\"serviceCode\":\"haircut\",\"startsAt\":\"" + start + "\"}",
                "{\"phone\":\"+5215512345678\",\"name\":\"Ana\",\"serviceCode\":\"HAIRCUT\",\"startsAt\":\"mañana\"}")) {
            mvc.perform(json(post("/admin/appointments").header("Authorization", admin), body)).andExpect(status().isBadRequest());
        }
        mvc.perform(json(post("/admin/appointments"), bookingBody("+5215512345678", "Ana", start))).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from appointment", Long.class)).isZero();
    }

    // ---------------------------------------------------------------- appointment actions

    @Test
    void completeAndNoShowOnlyOnceTheAppointmentStartedAndOnlyOnce() throws Exception {
        Long id = confirmed(customer("5215512345678", "Ana"), MONDAY, 0);

        mvc.perform(post("/admin/appointments/" + id + "/complete").header("Authorization", admin)).andExpect(status().isConflict());   // not started
        clock.now = startOf(id).plusSeconds(60);
        mvc.perform(post("/admin/appointments/" + id + "/complete").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.customerPhone").value("5215512345678"));
        mvc.perform(post("/admin/appointments/" + id + "/complete").header("Authorization", admin)).andExpect(status().isConflict());    // repeated
        mvc.perform(post("/admin/appointments/" + id + "/no-show").header("Authorization", admin)).andExpect(status().isConflict());

        Long other = confirmed(customer("5215598765432", "Luis"), MONDAY, 6);
        clock.now = startOf(other).plusSeconds(60);
        mvc.perform(post("/admin/appointments/" + other + "/no-show").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NO_SHOW"));
    }

    // ---------------------------------------------------------------- RN-56: why the shop cancels

    static final String LATE = "{\"reason\":\"CUSTOMER_LATE\",\"note\":\"Llegó 40 minutos tarde\"}";

    @Test
    void theShopSaysWhyItCancelsAndTheReasonIsKeptWithTheAppointment() throws Exception {
        Long id = confirmed(customer("5215512345678", "Ana"), MONDAY, 0);

        mvc.perform(json(post("/admin/appointments/" + id + "/cancel").header("Authorization", admin),
                        "{\"reason\":\"PERSONAL\",\"note\":\"  Tuve una emergencia  \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value("PERSONAL")).andExpect(jsonPath("$.cancelNote").value("Tuve una emergencia"));
        mvc.perform(get("/admin/appointments/" + id).header("Authorization", admin)).andExpect(jsonPath("$.cancelReason").value("PERSONAL"));
    }

    @Test
    void aCancellationWithoutAValidReasonOrWithALongNoteChangesNothing() throws Exception {
        Long id = confirmed(customer("5215512345678", "Ana"), MONDAY, 0);

        for (String body : List.of("{}", "{\"note\":\"sin motivo\"}", "{\"reason\":\"ABURRIDO\"}", "{\"reason\":null}",
                "{\"reason\":\"OTHER\",\"note\":\"" + "x".repeat(501) + "\"}")) {
            mvc.perform(json(post("/admin/appointments/" + id + "/cancel").header("Authorization", admin), body)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/admin/appointments/" + id).header("Authorization", admin)).andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void theNoShowReasonMarksANoShowOnceTheAppointmentStarted() throws Exception {
        Long id = confirmed(customer("5215512345678", "Ana"), MONDAY, 0);
        String noShow = "{\"reason\":\"CUSTOMER_NO_SHOW\"}";

        mvc.perform(json(post("/admin/appointments/" + id + "/cancel").header("Authorization", admin), noShow)).andExpect(status().isConflict());   // not started
        clock.now = startOf(id).plusSeconds(60);
        mvc.perform(json(post("/admin/appointments/" + id + "/cancel").header("Authorization", admin), noShow))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NO_SHOW")).andExpect(jsonPath("$.cancelReason").value("CUSTOMER_NO_SHOW"));
    }

    @Test
    void thePlainNoShowButtonAlsoRecordsTheReason() throws Exception {
        Long id = confirmed(customer("5215512345678", "Ana"), MONDAY, 0);
        clock.now = startOf(id).plusSeconds(60);

        mvc.perform(post("/admin/appointments/" + id + "/no-show").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cancelReason").value("CUSTOMER_NO_SHOW"));
    }

    @Test
    void theListOfReasonsIsServedForTheScreen() throws Exception {
        mvc.perform(get("/admin/cancellation-reasons").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].code").value("CUSTOMER_LATE")).andExpect(jsonPath("$[0].label").value("El cliente llegó muy tarde"))
                .andExpect(jsonPath("$[1].code").value("CUSTOMER_NO_SHOW")).andExpect(jsonPath("$[1].label").value("El cliente no llegó"))
                .andExpect(jsonPath("$[2].label").value("Detalle personal"));
        mvc.perform(get("/admin/cancellation-reasons")).andExpect(status().isUnauthorized());
    }

    @Test
    void theShopCancelsWithNoCutOffAndTheSlotIsFreeAtOnce() throws Exception {
        Long id = confirmed(customer("5215512345678", "Ana"), MONDAY, 0);
        Instant start = startOf(id);
        clock.now = start.minusSeconds(600);                                                     // ten minutes before: a customer could not

        mvc.perform(json(post("/admin/appointments/" + id + "/cancel").header("Authorization", admin), LATE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(availability.getSlots("HAIRCUT", MONDAY, ConversationFlowTest.START)).anyMatch(s -> s.startsAt().equals(start));
        mvc.perform(json(post("/admin/appointments/" + id + "/cancel").header("Authorization", admin), LATE)).andExpect(status().isConflict());
        mvc.perform(json(post("/admin/appointments/999999/cancel").header("Authorization", admin), LATE)).andExpect(status().isNotFound());
        mvc.perform(get("/admin/appointments/" + id).header("Authorization", admin)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(get("/admin/appointments/999999").header("Authorization", admin)).andExpect(status().isNotFound());
    }

    @Test
    void aNewBlockReportsTheAppointmentsItOverlapsButIsCreatedAnyway() throws Exception {
        Long id = confirmed(customer("5215512345678", "Ana"), MONDAY, 0);
        Instant start = startOf(id);

        mvc.perform(post("/admin/time-blocks").header("Authorization", admin).contentType("application/json")
                        .content("{\"startsAt\":\"" + start.minusSeconds(900) + "\",\"endsAt\":\"" + start.plusSeconds(3600) + "\",\"reason\":\"Doctor\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reason").value("Doctor"))
                .andExpect(jsonPath("$.affectedAppointments.length()").value(1))
                .andExpect(jsonPath("$.affectedAppointments[0].id").value(id))
                .andExpect(jsonPath("$.affectedAppointments[0].customerPhone").value("5215512345678"));
        assertThat(statusOf(id)).isEqualTo("CONFIRMED");               // nothing was cancelled for the admin

        mvc.perform(post("/admin/time-blocks").header("Authorization", admin).contentType("application/json")
                        .content("{\"startsAt\":\"2026-12-20T16:00:00Z\",\"endsAt\":\"2026-12-20T17:00:00Z\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.affectedAppointments.length()").value(0));
    }

    // ---------------------------------------------------------------- customers

    @Test
    void customersArePagedByPhoneWithoutRepeatsOrGapsAndShowCountsAndTheBlockedFlag() throws Exception {
        List<CustomerEntity> all = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            all.add(customer("521551000000" + i, "Cliente " + i));
        }
        confirmed(all.get(0), MONDAY, 0);
        Long cancelled = confirmed(all.get(0), MONDAY, 4);
        booking.cancel(cancelled, null, ConversationFlowTest.START);
        mvc.perform(post("/admin/blacklist").header("Authorization", admin).contentType("application/json")
                .content("{\"phone\":\"+" + all.get(1).getWaNumber() + "\",\"reason\":\"secreto interno\"}")).andExpect(status().isCreated());

        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            MvcResult page = getAs(admin, "/admin/customers?limit=2" + (cursor == null ? "" : "&cursor=" + cursor));
            assertThat(page.getResponse().getStatus()).isEqualTo(200);
            var node = json.readTree(page.getResponse().getContentAsString());
            node.get("items").forEach(item -> seen.add(item.get("phone").asString()));
            cursor = node.get("nextCursor").isNull() ? null : node.get("nextCursor").asString();
            pages++;
            assertThat(page.getResponse().getContentAsString()).doesNotContain("secreto interno");      // RN-40
        } while (cursor != null);

        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactly("5215510000001", "5215510000002", "5215510000003", "5215510000004", "5215510000005");

        mvc.perform(get("/admin/customers?limit=5").header("Authorization", admin))
                .andExpect(jsonPath("$.items[0].appointmentCounts.CONFIRMED").value(1))
                .andExpect(jsonPath("$.items[0].appointmentCounts.CANCELLED").value(1))
                .andExpect(jsonPath("$.items[0].blocked").value(false))
                .andExpect(jsonPath("$.items[1].blocked").value(true))
                .andExpect(jsonPath("$.items[2].appointmentCounts").isEmpty());
    }

    @Test
    void aPageOfCustomersCostsAFixedNumberOfQueries() throws Exception {
        for (int i = 1; i <= 8; i++) {
            confirmed(customer("521551000000" + i, "Cliente " + i), MONDAY, i);
        }
        getAs(admin, "/admin/customers?limit=2");
        long small = countStatements(() -> getAs(admin, "/admin/customers?limit=2"));
        long big = countStatements(() -> getAs(admin, "/admin/customers?limit=8"));
        assertThat(big).isEqualTo(small);
        assertThat(big).isLessThanOrEqualTo(4);
    }

    @Test
    void anAnonymizedCustomerDisappearsFromTheList() throws Exception {
        customer("5215510000001", "Ana López");
        CustomerEntity gone = customer("5215510000002", "Beto");
        mvc.perform(post("/admin/customers/" + gone.getId() + "/anonymize").header("Authorization", admin)).andExpect(status().isOk());

        mvc.perform(get("/admin/customers").header("Authorization", admin))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Ana López"));
        mvc.perform(get("/admin/customers").param("q", "eliminado").header("Authorization", admin)).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void pickerSearchReturnsFewLightRowsAndSkipsAnonymizedCustomers() throws Exception {
        customer("5215510000001", "Ana López");
        customer("5215510000002", "Ana Pérez");
        customer("deleted-9", "Cliente eliminado");
        for (int i = 10; i < 25; i++) {
            customer("52155100000" + i, "Beto " + i);
        }

        mvc.perform(get("/admin/customers/search").param("q", "ana").header("Authorization", admin))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("Ana López"))
                .andExpect(jsonPath("$[0].phone").value("5215510000001"))
                .andExpect(jsonPath("$[0].id").isNumber());
        mvc.perform(get("/admin/customers/search").header("Authorization", admin)).andExpect(jsonPath("$.length()").value(10));
        mvc.perform(get("/admin/customers/search").param("q", "eliminado").header("Authorization", admin)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/admin/customers/search").param("limit", "21").header("Authorization", admin)).andExpect(status().isBadRequest());
    }

    @Test
    void searchMatchesNameOrPhoneAndTakesPercentAndUnderscoreLiterally() throws Exception {
        customer("5215510000001", "Ana 50% López");
        customer("5215510000002", "Ana López");
        customer("5215510000003", "Juan_Pérez");
        customer("5215510000004", "Juan Pérez");

        mvc.perform(get("/admin/customers").param("q", "50%").header("Authorization", admin)).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].phone").value("5215510000001"));
        mvc.perform(get("/admin/customers").param("q", "juan_p").header("Authorization", admin)).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].phone").value("5215510000003"));
        mvc.perform(get("/admin/customers").param("q", "LÓPEZ").header("Authorization", admin)).andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(get("/admin/customers").param("q", "0004").header("Authorization", admin)).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/admin/customers?limit=0").header("Authorization", admin)).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/customers?cursor=abc").header("Authorization", admin)).andExpect(status().isBadRequest());
    }

    @Test
    void oneCustomerShowsTheirLatestAppointments() throws Exception {
        CustomerEntity ana = customer("5215512345678", "Ana López");
        confirmed(ana, MONDAY, 0);
        mvc.perform(get("/admin/customers/" + ana.getId()).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("5215512345678"))
                .andExpect(jsonPath("$.recentAppointments.length()").value(1))
                .andExpect(jsonPath("$.recentAppointments[0].serviceName").value("Corte de cabello"));
        mvc.perform(get("/admin/customers/999999").header("Authorization", admin)).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- superadmin only

    @Test
    void theSystemRoutesAreForTheSuperadminOnly() throws Exception {
        for (String path : List.of("/admin/system/audit/auth", "/admin/system/audit/blacklist", "/admin/system/ai-usage", "/admin/system/health")) {
            mvc.perform(get(path).header("Authorization", admin)).andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization", boss)).andExpect(status().isOk());
        }
    }

    @Test
    void theAuthAuditPagesByTimeAndIdSoRowsSharingATimestampAreNeitherSkippedNorRepeated() throws Exception {
        for (int i = 0; i < 5; i++) {
            jdbc.update("insert into auth_audit_log (event, email_attempted, created_at) values ('LOGIN_FAILED', ?, timestamptz '2026-01-01 00:00:00.123456+00')", "x" + i + "@example.com");
        }
        Set<Long> ids = new HashSet<>();
        String cursor = null;
        int pages = 0;
        do {
            var node = json.readTree(getAs(boss, "/admin/system/audit/auth?event=LOGIN_FAILED&limit=2" + (cursor == null ? "" : "&cursor=" + cursor)).getResponse().getContentAsString());
            node.get("items").forEach(item -> assertThat(ids.add(item.get("id").asLong())).as("no row twice").isTrue());
            cursor = node.get("nextCursor").isNull() ? null : node.get("nextCursor").asString();
            pages++;
        } while (cursor != null);
        assertThat(ids).hasSize(5);
        assertThat(pages).isEqualTo(3);

        mvc.perform(get("/admin/system/audit/auth?event=LOGIN_SUCCESS").header("Authorization", boss))
                .andExpect(jsonPath("$.items[0].event").value("LOGIN_SUCCESS"))
                ;
        mvc.perform(get("/admin/system/audit/auth?event=NOPE").header("Authorization", boss)).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/system/audit/auth?cursor=junk").header("Authorization", boss)).andExpect(status().isBadRequest());
    }

    @Test
    void theAuthAuditCanBeFilteredByUserAndNeverShowsASecret() throws Exception {
        Long ownerId = jdbc.queryForObject("select user_id from app_user where email = 'owner@example.com'", Long.class);
        MvcResult mine = getAs(boss, "/admin/system/audit/auth?userId=" + ownerId);
        assertThat(json.readTree(mine.getResponse().getContentAsString()).get("items")).isNotEmpty()
                .allSatisfy(item -> assertThat(item.get("userId").asLong()).isEqualTo(ownerId));
        assertThat(mine.getResponse().getContentAsString()).doesNotContain(PASSWORD).doesNotContain(admin.substring("Bearer ".length()));
    }

    @Test
    void theBlacklistAuditShowsAddAndRemoveNewestFirst() throws Exception {
        MvcResult added = mvc.perform(post("/admin/blacklist").header("Authorization", admin).contentType("application/json")
                .content("{\"phone\":\"+5215512345678\",\"reason\":\"abuso\"}")).andExpect(status().isCreated()).andReturn();
        long entry = json.readTree(added.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(delete("/admin/blacklist/" + entry).header("Authorization", admin)).andExpect(status().isNoContent());

        mvc.perform(get("/admin/system/audit/blacklist").header("Authorization", boss))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].event").value("REMOVE"))
                .andExpect(jsonPath("$.items[1].event").value("ADD"));
        mvc.perform(get("/admin/system/audit/blacklist?action=ADD").header("Authorization", boss)).andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void aiUsageSumsTokensPerDayAndModelAndShowsTheBudget() throws Exception {
        CustomerEntity ana = customer("5215512345678", "Ana");
        jdbc.update("insert into conversation (customer_id) values (?)", ana.getId());
        Long conversation = jdbc.queryForObject("select conversation_id from conversation", Long.class);
        jdbc.update("insert into ai_usage (conversation_id, model, input_tokens, output_tokens, created_at) values (?, 'm1', 100, 20, timestamptz '2026-11-27 10:00:00+00')", conversation);
        jdbc.update("insert into ai_usage (conversation_id, model, input_tokens, output_tokens, created_at) values (?, 'm1', 50, 10, timestamptz '2026-11-27 11:00:00+00')", conversation);
        jdbc.update("insert into ai_usage (conversation_id, model, input_tokens, output_tokens, created_at) values (?, 'm1', 7, 3, timestamptz '2026-11-20 11:00:00+00')", conversation);
        jdbc.update("insert into ai_usage (conversation_id, model, input_tokens, output_tokens, created_at) values (?, 'm1', 9, 9, timestamptz '2026-01-01 11:00:00+00')", conversation);

        mvc.perform(get("/admin/system/ai-usage?days=14").header("Authorization", boss))
                .andExpect(jsonPath("$.days").value(14))
                .andExpect(jsonPath("$.perDay.length()").value(2))                      // the January row is out of range
                .andExpect(jsonPath("$.perDay[0].day").value("2026-11-27"))
                .andExpect(jsonPath("$.perDay[0].inputTokens").value(150))
                .andExpect(jsonPath("$.perDay[0].outputTokens").value(30))
                .andExpect(jsonPath("$.perDay[0].calls").value(2))
                .andExpect(jsonPath("$.tokensLast24Hours").value(180))
                .andExpect(jsonPath("$.dailyTokenBudget").value(200000));
        mvc.perform(get("/admin/system/ai-usage?days=0").header("Authorization", boss)).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/system/ai-usage?days=91").header("Authorization", boss)).andExpect(status().isBadRequest());
    }

    @Test
    void healthReportsTheDatabaseTheQueuesAndWhatIsConfiguredButNoSecret() throws Exception {
        jdbc.update("insert into job (queue, payload, max_attempts, run_at) values ('whatsapp-send', '{}'::jsonb, 3, now())");
        MvcResult result = getAs(boss, "/admin/system/health");
        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("token", "secret", "password");
        mvc.perform(get("/admin/system/health").header("Authorization", boss))
                .andExpect(jsonPath("$.database").value(true))
                .andExpect(jsonPath("$.jobsByQueueAndStatus['whatsapp-send'].PENDING").value(1))
                .andExpect(jsonPath("$.whatsappConfigured").value(true))      // the test profile sets the token and the number
                .andExpect(jsonPath("$.aiEnabled").value(false))
                .andExpect(jsonPath("$.aiModel").doesNotExist());
    }
}
