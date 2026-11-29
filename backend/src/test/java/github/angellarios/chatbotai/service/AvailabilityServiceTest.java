package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.ServiceEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.repository.ServiceRepository;
import github.angellarios.chatbotai.service.availability.Slot;
import github.angellarios.chatbotai.service.availability.StartCheck;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * RN-14..RN-20 against the real database: the service reads hours, appointments and blocks and gives the
 * same answers as the pure calculation. "Now" is fixed so the tests never depend on the real date.
 */
class AvailabilityServiceTest extends ApiTestSupport {

    static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z"); // Friday 06:00 in Mexico City
    static final LocalDate TUESDAY = LocalDate.parse("2026-12-01");
    static final LocalDate SUNDAY = LocalDate.parse("2026-11-29");

    @Autowired
    AvailabilityService availability;
    @Autowired
    AppointmentRepository appointments;
    @Autowired
    CustomerRepository customers;
    @Autowired
    ServiceRepository services;

    CustomerEntity customer;

    @BeforeEach
    void setUp() {
        resetShop();
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber("5215512345678");
        customer = customers.saveAndFlush(c);
    }

    static Instant mx(String time) {
        return OffsetDateTime.parse(TUESDAY + "T" + time + ":00-06:00").toInstant();
    }

    AppointmentEntity book(String from, String to, AppointmentStatus status, Instant expiresAt) {
        ServiceEntity haircut = services.findByCodeAndActiveTrue("HAIRCUT").orElseThrow();
        AppointmentEntity row = new AppointmentEntity();
        row.setCustomerId(customer.getId());
        row.setServiceId(haircut.getId());
        row.setStatus(status);
        row.setStartsAt(mx(from));
        row.setEndsAt(mx(to));
        row.setExpiresAt(expiresAt);
        row.setPriceCentsSnapshot(15_000);
        row.setDurationMinutesSnapshot((short) 30);
        row.setCustomerNameSnapshot("Ana");
        return appointments.saveAndFlush(row);
    }

    AppointmentEntity confirmed(String from, String to) {
        return book(from, to, AppointmentStatus.CONFIRMED, null);
    }

    List<String> times(String service, LocalDate day) {
        return availability.getSlots(service, day, NOW).stream().map(s -> s.time().toString()).toList();
    }

    @Test
    void anEmptyTuesdayOffersTheWholeGridFromTheSeededHours() {
        List<Slot> slots = availability.getSlots("HAIRCUT", TUESDAY, NOW);
        assertThat(slots).hasSize(39);
        assertThat(slots.getFirst().time().toString()).isEqualTo("10:00");
        assertThat(slots.getFirst().startsAt()).isEqualTo(Instant.parse("2026-12-01T16:00:00Z")); // 10:00 in Mexico City
        assertThat(slots.getLast().time().toString()).isEqualTo("19:30");
    }

    @Test
    void theDurationOfTheServiceDecidesTheLastSlot() {
        assertThat(times("COMBO", TUESDAY).getLast()).isEqualTo("19:15");  // 45 minutes
        assertThat(times("BEARD", TUESDAY).getLast()).isEqualTo("19:30");  // 20 minutes: 19:45 would end at 20:05
    }

    @Test
    void aClosedWeekdayHasNoSlots() {
        assertThat(times("HAIRCUT", SUNDAY)).isEmpty();
    }

    @Test
    void aConfirmedAppointmentRemovesTheSlotsItOverlaps() {
        confirmed("11:00", "11:30");
        List<String> result = times("HAIRCUT", TUESDAY);
        assertThat(result).contains("10:30", "11:30").doesNotContain("10:45", "11:00", "11:15");
    }

    @Test
    void anUnexpiredHoldBlocksButAnExpiredOneDoesNot() {
        book("11:00", "11:30", AppointmentStatus.HELD, NOW.plus(5, ChronoUnit.MINUTES));
        book("15:00", "15:30", AppointmentStatus.HELD, NOW.minus(1, ChronoUnit.MINUTES));
        List<String> result = times("HAIRCUT", TUESDAY);
        assertThat(result).doesNotContain("11:00");
        assertThat(result).contains("15:00"); // RN-22: an expired hold no longer occupies the agenda
    }

    @Test
    void cancelledCompletedNoShowAndExpiredAppointmentsFreeTheSlot() {
        book("10:00", "10:30", AppointmentStatus.CANCELLED, null);
        book("10:30", "11:00", AppointmentStatus.COMPLETED, null);
        book("11:00", "11:30", AppointmentStatus.NO_SHOW, null);
        book("11:30", "12:00", AppointmentStatus.EXPIRED, null);
        assertThat(times("HAIRCUT", TUESDAY)).hasSize(39);
    }

    @Test
    void aManualBlockRemovesSlotsToo() {
        jdbc.update("insert into time_block (starts_at, ends_at, reason) values (?::timestamptz, ?::timestamptz, 'Dentista')",
                mx("12:00").toString(), mx("13:00").toString());
        List<String> result = times("HAIRCUT", TUESDAY);
        assertThat(result).doesNotContain("12:00", "12:45").contains("11:30", "13:00");
    }

    @Test
    void theBufferFromTheSettingsKeepsTimeFreeAroundAppointments() {
        jdbc.update("update shop_settings set buffer_minutes = 10");
        shopService.clearCache();
        confirmed("11:00", "11:30");
        List<String> result = times("HAIRCUT", TUESDAY);
        assertThat(result).contains("10:15").doesNotContain("10:30", "11:30").contains("11:45");
    }

    @Test
    void theGridLeadTimeAndWindowComeFromTheSettings() {
        jdbc.update("update shop_settings set slot_grid_minutes = 30, min_lead_minutes = 0, max_window_days = 3");
        shopService.clearCache();
        assertThat(times("HAIRCUT", TUESDAY)).isEmpty(); // the 1st is 4 days away, window is 3
        jdbc.update("update shop_settings set max_window_days = 30");
        shopService.clearCache();
        assertThat(times("HAIRCUT", TUESDAY).subList(0, 3)).containsExactly("10:00", "10:30", "11:00");
    }

    @Test
    void anAppointmentJustAfterMidnightInTheNextUtcDayStillBlocks() {
        // 19:00-19:30 local is 01:00-01:30 UTC of the NEXT day: the busy query must look past the local day
        confirmed("19:00", "19:30");
        assertThat(times("HAIRCUT", TUESDAY)).doesNotContain("19:00", "18:45", "19:15").contains("18:30", "19:30");
    }

    @Test
    void anUnknownOrDisabledServiceIsNotFound() {
        assertThatThrownBy(() -> availability.getSlots("NOPE", TUESDAY, NOW)).isInstanceOf(ResourceNotFoundException.class);
        services.findByCodeAndActiveTrue("BEARD").ifPresent(s -> {
            s.setActive(false);
            services.saveAndFlush(s);
        });
        assertThatThrownBy(() -> availability.getSlots("BEARD", TUESDAY, NOW)).isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------------------------------------------------------------- checkStart

    @Test
    void checkStartSaysOkInvalidOrTaken() {
        confirmed("11:00", "11:30");
        assertThat(availability.checkStart("HAIRCUT", mx("10:00"), NOW)).isInstanceOf(StartCheck.Ok.class);
        assertThat(availability.checkStart("HAIRCUT", mx("11:00"), NOW)).isInstanceOf(StartCheck.Taken.class);
        assertThat(availability.checkStart("HAIRCUT", mx("11:10"), NOW)).isInstanceOf(StartCheck.Invalid.class); // off the grid
        assertThat(availability.checkStart("HAIRCUT", mx("09:00"), NOW)).isInstanceOf(StartCheck.Invalid.class); // before opening
        assertThat(availability.checkStart("HAIRCUT", mx("20:00"), NOW)).isInstanceOf(StartCheck.Invalid.class); // after closing
        assertThat(availability.checkStart("HAIRCUT", Instant.parse("2026-11-29T17:00:00Z"), NOW)).isInstanceOf(StartCheck.Invalid.class); // Sunday
        assertThat(availability.checkStart("HAIRCUT", Instant.parse("2026-11-20T17:00:00Z"), NOW)).isInstanceOf(StartCheck.Invalid.class); // past
    }

    @Test
    void checkStartCarriesTheServiceWithItsDurationForTheBookingToUse() {
        StartCheck result = availability.checkStart("COMBO", mx("10:00"), NOW);
        assertThat(result).isInstanceOfSatisfying(StartCheck.Ok.class, ok -> {
            assertThat(ok.service().getDurationMinutes()).isEqualTo((short) 45);
            assertThat(ok.slot().endsAt()).isEqualTo(mx("10:45"));
        });
    }

    @Test
    void aTimeInsideTheBreakIsInvalidNotTaken() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        String admin = bearer(login("owner@example.com").accessToken());
        mvc.perform(json(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/admin/hours/2").header("Authorization", admin),
                "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\",\"breakStartsAt\":\"14:00\",\"breakEndsAt\":\"15:00\"}")).andExpect(status().isOk());
        assertThat(availability.checkStart("HAIRCUT", mx("14:00"), NOW)).isInstanceOf(StartCheck.Invalid.class);
        assertThat(availability.checkStart("HAIRCUT", mx("13:30"), NOW)).isInstanceOf(StartCheck.Ok.class);
        assertThat(availability.checkStart("HAIRCUT", mx("15:00"), NOW)).isInstanceOf(StartCheck.Ok.class);
    }

    // ---------------------------------------------------------------- days with room (the day menu of the conversation)

    @Test
    void daysWithSlotsListsTheOpenDaysInOrderAndSkipsClosedOnes() {
        // from Friday 2026-11-27: Sunday 29th is closed, and the seeded shop opens Monday to Saturday
        List<LocalDate> days = availability.daysWithSlots("HAIRCUT", LocalDate.parse("2026-11-27"), 12, NOW);
        assertThat(days).extracting(LocalDate::toString).containsExactly(
                "2026-11-27", "2026-11-28", "2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-07", "2026-12-08"); // both Sundays skipped
    }

    @Test
    void daysWithSlotsDropsADayThatIsFullOrBlocked() {
        // fill every slot of Tuesday with back-to-back confirmed appointments, and block Wednesday completely
        for (int minute = 10 * 60; minute < 20 * 60; minute += 30) {
            String from = "%02d:%02d".formatted(minute / 60, minute % 60);
            String to = "%02d:%02d".formatted((minute + 30) / 60, (minute + 30) % 60);
            confirmed(from, to);
        }
        jdbc.update("insert into time_block (starts_at, ends_at) values (?::timestamptz, ?::timestamptz)", "2026-12-02T00:00:00-06:00", "2026-12-03T00:00:00-06:00");
        List<LocalDate> days = availability.daysWithSlots("HAIRCUT", LocalDate.parse("2026-11-30"), 5, NOW);
        assertThat(days).extracting(LocalDate::toString).containsExactly("2026-11-30", "2026-12-03", "2026-12-04");
    }

    @Test
    void daysWithSlotsHonorsTheBookingWindowAndLeadTime() {
        // at 18:30 local the 19:30 slot (it ends exactly at closing) is still bookable with a 60-minute lead time...
        assertThat(availability.daysWithSlots("HAIRCUT", LocalDate.parse("2026-11-27"), 3, Instant.parse("2026-11-28T00:30:00Z")))
                .extracting(LocalDate::toString).contains("2026-11-27");
        // ...but at 19:00 local nothing is left today: the earliest start would be 20:00
        assertThat(availability.daysWithSlots("HAIRCUT", LocalDate.parse("2026-11-27"), 3, Instant.parse("2026-11-28T01:00:00Z")))
                .extracting(LocalDate::toString).doesNotContain("2026-11-27").contains("2026-11-28");
        // nothing beyond the 30-day window
        assertThat(availability.daysWithSlots("HAIRCUT", LocalDate.parse("2027-02-01"), 5, NOW)).isEmpty();
    }

    @Test
    void daysWithSlotsCostsTheSameFewQueriesForOneDayOrFourteen() throws Exception {
        availability.daysWithSlots("HAIRCUT", LocalDate.parse("2026-11-27"), 1, NOW); // warm the settings cache
        long one = countStatements(() -> availability.daysWithSlots("HAIRCUT", LocalDate.parse("2026-11-27"), 1, NOW));
        long fourteen = countStatements(() -> availability.daysWithSlots("HAIRCUT", LocalDate.parse("2026-11-27"), 14, NOW));
        assertThat(fourteen).isEqualTo(one);
        assertThat(fourteen).isLessThanOrEqualTo(4); // the service, the hours, the busy time
    }

    @Test
    void daysWithSlotsRefusesAnUnknownService() {
        assertThatThrownBy(() -> availability.daysWithSlots("NOPE", LocalDate.parse("2026-11-27"), 3, NOW)).isInstanceOf(ResourceNotFoundException.class);
    }
    // ---------------------------------------------------------------- query count

    @Test
    void anEmptyDayAndAFullOneCostTheSameFewQueries() throws Exception {
        availability.getSlots("HAIRCUT", TUESDAY, NOW); // warm the settings cache
        long empty = countStatements(() -> availability.getSlots("HAIRCUT", TUESDAY, NOW));
        for (int i = 0; i < 10; i++) {
            String from = "%02d:%02d".formatted((10 * 60 + i * 30) / 60, (10 * 60 + i * 30) % 60);
            String to = "%02d:%02d".formatted((10 * 60 + i * 30 + 30) / 60, (10 * 60 + i * 30 + 30) % 60);
            confirmed(from, to);
        }
        long full = countStatements(() -> availability.getSlots("HAIRCUT", TUESDAY, NOW));
        assertThat(times("HAIRCUT", TUESDAY).size()).isLessThan(39);
        assertThat(full).isEqualTo(empty);
        assertThat(full).isLessThanOrEqualTo(3); // the service, the hours, the busy time
    }

    // ---------------------------------------------------------------- the admin endpoint

    @Test
    void theAdminSeesWhatTheBotWouldOffer() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        String admin = bearer(login("owner@example.com").accessToken());
        LocalDate monday = LocalDate.now().plusDays(3);
        while (monday.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) {
            monday = monday.plusDays(1);
        }
        mvc.perform(get("/admin/availability").header("Authorization", admin).param("date", monday.toString()).param("service", "HAIRCUT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("HAIRCUT")).andExpect(jsonPath("$.timeZone").value("America/Mexico_City"))
                .andExpect(jsonPath("$.date").value(monday.toString()))
                .andExpect(jsonPath("$.slots[0].time").value("10:00")).andExpect(jsonPath("$.slots[0].startsAt").isNotEmpty());
    }

    @Test
    void theEndpointRefusesBadInputAndUnknownServicesAndAnonymousCallers() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        String admin = bearer(login("owner@example.com").accessToken());
        mvc.perform(get("/admin/availability").header("Authorization", admin).param("date", "2026-02-31").param("service", "HAIRCUT")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/availability").header("Authorization", admin).param("date", "tomorrow").param("service", "HAIRCUT")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/availability").header("Authorization", admin).param("date", "2026-12-01").param("service", "haircut")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/availability").header("Authorization", admin).param("service", "HAIRCUT")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/availability").header("Authorization", admin).param("date", "2026-12-01").param("service", "NOPE")).andExpect(status().isNotFound());
        mvc.perform(get("/admin/availability").param("date", "2026-12-01").param("service", "HAIRCUT")).andExpect(status().isUnauthorized());
    }
}

