package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.exception.ActiveLimitReachedException;
import github.angellarios.chatbotai.exception.BusinessException;
import github.angellarios.chatbotai.exception.CustomerNameRequiredException;
import github.angellarios.chatbotai.exception.HoldExpiredException;
import github.angellarios.chatbotai.exception.InvalidStatusTransitionException;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.exception.SlotNotAvailableException;
import github.angellarios.chatbotai.exception.SlotTakenException;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.ServiceEntity;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.repository.ServiceRepository;
import github.angellarios.chatbotai.scheduler.ExpireHoldsJob;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * RN-21..RN-26 against the real database. "Now" is fixed (Friday 06:00 in Mexico City) and the booked day is the
 * Tuesday after, so nothing depends on the real date.
 */
class BookingServiceTest extends ApiTestSupport {

    static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z");

    @Autowired
    BookingService booking;
    @Autowired
    AppointmentRepository appointments;
    @Autowired
    CustomerRepository customers;
    @Autowired
    ServiceRepository services;

    CustomerEntity ana;
    int phone;

    @BeforeEach
    void setUp() {
        resetShop();
        phone = 0;
        ana = customer("Ana");
    }

    CustomerEntity customer(String name) {
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber("52155" + String.format("%08d", ++phone));
        c.setName(name);
        return customers.saveAndFlush(c);
    }

    static Instant mx(String time) {
        return OffsetDateTime.parse("2026-12-01T" + time + ":00-06:00").toInstant();
    }

    AppointmentEntity hold(CustomerEntity who, String service, String time) {
        return booking.createHold(who.getId(), service, mx(time), null, NOW);
    }

    AppointmentEntity confirmedAt(CustomerEntity who, String time) {
        return booking.confirm(hold(who, "HAIRCUT", time).getId(), who.getId(), NOW.plus(1, ChronoUnit.MINUTES));
    }

    void setSetting(String column, int value) {
        jdbc.update("update shop_settings set " + column + " = ?", value);
        shopService.clearCache();
    }

    // =============================================================== createHold

    @Test
    void createsAHeldAppointmentThatExpiresInFiveMinutesWithTheSnapshots() {
        AppointmentEntity held = hold(ana, "COMBO", "10:00");
        assertThat(held.getStatus()).isEqualTo(AppointmentStatus.HELD);
        assertThat(held.getStartsAt()).isEqualTo(Instant.parse("2026-12-01T16:00:00Z"));
        assertThat(held.getEndsAt()).isEqualTo(Instant.parse("2026-12-01T16:45:00Z")); // the COMBO lasts 45 minutes
        assertThat(held.getExpiresAt()).isEqualTo(NOW.plus(5, ChronoUnit.MINUTES));    // RN-22
        assertThat(held.getPriceCentsSnapshot()).isEqualTo(22_000);                    // RN-04
        assertThat(held.getCurrencySnapshot()).isEqualTo("MXN");
        assertThat(held.getDurationMinutesSnapshot()).isEqualTo((short) 45);
        assertThat(held.getCustomerNameSnapshot()).isEqualTo("Ana");
    }

    @Test
    void theHoldMinutesComeFromTheSettings() {
        setSetting("hold_minutes", 10);
        assertThat(hold(ana, "HAIRCUT", "10:00").getExpiresAt()).isEqualTo(NOW.plus(10, ChronoUnit.MINUTES));
    }

    @Test
    void usesTheStoredNameOrTheOneGivenAndRefusesWhenThereIsNone() {
        assertThat(hold(ana, "HAIRCUT", "10:00").getCustomerNameSnapshot()).isEqualTo("Ana");
        assertThat(booking.createHold(ana.getId(), "HAIRCUT", mx("11:00"), "  Ana María ", NOW).getCustomerNameSnapshot()).isEqualTo("Ana María");

        CustomerEntity nameless = customer(null);
        assertThatThrownBy(() -> hold(nameless, "HAIRCUT", "12:00")).isInstanceOf(CustomerNameRequiredException.class);
        assertThatThrownBy(() -> booking.createHold(nameless.getId(), "HAIRCUT", mx("12:00"), "   ", NOW)).isInstanceOf(CustomerNameRequiredException.class);
        assertThat(booking.createHold(nameless.getId(), "HAIRCUT", mx("12:00"), "Luis", NOW).getCustomerNameSnapshot()).isEqualTo("Luis");
    }

    @Test
    void refusesUnknownCustomersAndServices() {
        assertThatThrownBy(() -> booking.createHold(999_999L, "HAIRCUT", mx("10:00"), "X", NOW)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> hold(ana, "NOPE", "10:00")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void refusesTimesThatAreNotRealSlots() {
        for (String time : new String[] {"10:10", "09:45", "19:45", "03:00"}) {   // off the grid, before opening, would end after closing, night
            assertThatThrownBy(() -> hold(ana, "HAIRCUT", time)).as(time).isInstanceOf(SlotNotAvailableException.class);
        }
        assertThatThrownBy(() -> booking.createHold(ana.getId(), "HAIRCUT", Instant.parse("2026-11-29T17:00:00Z"), null, NOW))   // a Sunday
                .isInstanceOf(SlotNotAvailableException.class);
        assertThatThrownBy(() -> booking.createHold(ana.getId(), "HAIRCUT", Instant.parse("2026-11-20T17:00:00Z"), null, NOW))   // the past
                .isInstanceOf(SlotNotAvailableException.class);
        assertThatThrownBy(() -> booking.createHold(ana.getId(), "HAIRCUT", Instant.parse("2027-02-02T17:00:00Z"), null, NOW))   // beyond the window
                .isInstanceOf(SlotNotAvailableException.class);
        assertThat(appointments.count()).isZero();
    }

    @Test
    void aTimeThatIsTakenIsRefusedButAdjacentOnesAreFine() {
        CustomerEntity luis = customer("Luis");
        confirmedAt(luis, "11:00");                                          // 11:00-11:30 confirmed
        hold(customer("Pedro"), "HAIRCUT", "12:00");                         // 12:00-12:30 held, not expired
        assertThatThrownBy(() -> hold(ana, "HAIRCUT", "11:00")).isInstanceOf(SlotTakenException.class);
        assertThatThrownBy(() -> hold(ana, "HAIRCUT", "11:15")).isInstanceOf(SlotTakenException.class);
        assertThatThrownBy(() -> hold(ana, "HAIRCUT", "12:00")).isInstanceOf(SlotTakenException.class);
        hold(ana, "HAIRCUT", "10:30");                                       // ends exactly when 11:00 starts
        hold(ana, "HAIRCUT", "11:30");                                       // starts exactly when 11:00 ends
    }

    @Test
    void theBufferFromTheSettingsAppliesToNewHolds() {
        setSetting("buffer_minutes", 10);
        confirmedAt(customer("Luis"), "11:00");
        assertThatThrownBy(() -> hold(ana, "HAIRCUT", "11:30")).isInstanceOf(SlotTakenException.class);
        assertThat(hold(ana, "HAIRCUT", "11:45").getStatus()).isEqualTo(AppointmentStatus.HELD);
    }

    @Test
    void anExpiredHoldNoLongerBlocksAndIsSweptWhenSomeoneNewTakesItsPlace() {
        AppointmentEntity old = hold(customer("Luis"), "HAIRCUT", "11:00");            // expires at NOW + 5 min
        Instant later = NOW.plus(6, ChronoUnit.MINUTES);
        AppointmentEntity mine = booking.createHold(ana.getId(), "HAIRCUT", mx("11:00"), null, later);   // RN-22: the same time is free again
        assertThat(mine.getStatus()).isEqualTo(AppointmentStatus.HELD);
        assertThat(appointments.findById(old.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
    }

    @Test
    void aFailedHoldLeavesNothingBehind() {
        confirmedAt(customer("Luis"), "11:00");
        long before = appointments.count();
        assertThatThrownBy(() -> hold(ana, "HAIRCUT", "11:00")).isInstanceOf(SlotTakenException.class);
        assertThat(appointments.count()).isEqualTo(before);
    }

    @Test
    void changingThePriceOrDurationLaterNeverAltersAnExistingAppointment() {
        AppointmentEntity held = hold(ana, "HAIRCUT", "10:00");
        ServiceEntity haircut = services.findByCodeAndActiveTrue("HAIRCUT").orElseThrow();
        haircut.setPriceCents(99_000);
        haircut.setDurationMinutes((short) 60);
        services.saveAndFlush(haircut);
        AppointmentEntity after = appointments.findById(held.getId()).orElseThrow();
        assertThat(after.getPriceCentsSnapshot()).isEqualTo(15_000);                   // RN-03, RN-04
        assertThat(after.getDurationMinutesSnapshot()).isEqualTo((short) 30);
        assertThat(after.getEndsAt()).isEqualTo(mx("10:30"));
    }

    // =============================================================== active-appointment limit (RN-26)

    @Test
    void aCustomerHasAtMostTwoActiveAppointments() {
        hold(ana, "HAIRCUT", "10:00");
        confirmedAt(ana, "11:00");
        assertThatThrownBy(() -> hold(ana, "HAIRCUT", "12:00")).isInstanceOfSatisfying(ActiveLimitReachedException.class, e -> assertThat(e.getLimit()).isEqualTo(2));
        hold(customer("Luis"), "HAIRCUT", "12:00"); // another customer is not affected
    }

    @Test
    void anExpiredHoldAndAnAppointmentThatEndedDoNotCount() {
        hold(ana, "HAIRCUT", "10:00");
        hold(ana, "HAIRCUT", "11:00");
        Instant later = NOW.plus(6, ChronoUnit.MINUTES); // both holds are now expired
        assertThat(booking.createHold(ana.getId(), "HAIRCUT", mx("13:00"), null, later).getStatus()).isEqualTo(AppointmentStatus.HELD);

        // a confirmed appointment that already ended no longer counts either
        CustomerEntity luis = customer("Luis");
        AppointmentEntity first = confirmedAt(luis, "14:00");
        confirmedAt(luis, "15:00");
        Instant afterBoth = mx("16:00");
        assertThatThrownBy(() -> booking.createHold(luis.getId(), "HAIRCUT", mx("16:30"), null, mx("14:10"))).isInstanceOf(ActiveLimitReachedException.class);
        assertThat(booking.createHold(luis.getId(), "HAIRCUT", mx("17:00"), null, afterBoth).getStatus()).isEqualTo(AppointmentStatus.HELD);
        assertThat(first.getId()).isNotNull();
    }

    @Test
    void theLimitComesFromTheSettings() {
        setSetting("max_active_appointments", 1);
        hold(ana, "HAIRCUT", "10:00");
        assertThatThrownBy(() -> hold(ana, "HAIRCUT", "11:00")).isInstanceOf(ActiveLimitReachedException.class);
        setSetting("max_active_appointments", 3);
        hold(ana, "HAIRCUT", "11:00");
        hold(ana, "HAIRCUT", "12:00");
    }

    @Test
    void fiveParallelRequestsFromOneCustomerGetExactlyTwoHolds() throws Exception {
        List<String> outcomes = runParallel(5, i -> () -> hold(ana, "HAIRCUT", String.format("%02d:00", 10 + i)));
        assertThat(outcomes.stream().filter("OK"::equals)).hasSize(2);
        assertThat(outcomes.stream().filter("ActiveLimitReachedException"::equals)).hasSize(3);
        assertThat(appointments.count()).isEqualTo(2);
    }

    // =============================================================== concurrency (RN-23, RN-24): the mandatory tests

    @Test
    void twentySimultaneousAttemptsAtTheSameSlotLeaveExactlyOneWinner() throws Exception {
        List<CustomerEntity> people = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            people.add(customer("Cliente " + i));
        }
        List<String> outcomes = runParallel(20, i -> () -> hold(people.get(i), "HAIRCUT", "10:00"));
        assertThat(outcomes.stream().filter("OK"::equals)).hasSize(1);
        assertThat(outcomes.stream().filter("SlotTakenException"::equals)).hasSize(19);   // nobody gets a 500
        assertThat(appointments.count()).isEqualTo(1);
    }

    @Test
    void partiallyOverlappingAttemptsNeverLeaveTwoWinnersThatOverlap() throws Exception {
        List<CustomerEntity> people = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            people.add(customer("Cliente " + i));
        }
        // 12 attempts starting every 15 minutes: 10:00, 10:15, ... each lasts 30 minutes, so neighbours overlap
        List<String> outcomes = runParallel(12, i -> () -> hold(people.get(i), "HAIRCUT", String.format("%02d:%02d", 10 + (i * 15) / 60, (i * 15) % 60)));
        assertThat(outcomes).allMatch(o -> o.equals("OK") || o.equals("SlotTakenException"), "only OK or SlotTaken, never a server error");
        List<AppointmentEntity> winners = appointments.findAll().stream().sorted(Comparator.comparing(AppointmentEntity::getStartsAt)).toList();
        assertThat(winners).isNotEmpty();
        for (int i = 1; i < winners.size(); i++) {
            assertThat(winners.get(i).getStartsAt()).isAfterOrEqualTo(winners.get(i - 1).getEndsAt());
        }
        assertThat(winners).hasSize((int) outcomes.stream().filter("OK"::equals).count());
    }

    /** Starts {@code n} tasks at the same moment and returns "OK" or the exception class name of each. */
    private List<String> runParallel(int n, java.util.function.IntFunction<Runnable> task) throws Exception {
        List<String> outcomes = new CopyOnWriteArrayList<>();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Runnable work = task.apply(i);
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        work.run();
                        outcomes.add("OK");
                    } catch (RuntimeException e) {
                        outcomes.add(e.getClass().getSimpleName());
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        return outcomes;
    }

    // =============================================================== confirm (RN-09, RN-22)

    @Test
    void confirmingAHoldMakesItConfirmedAndClearsTheExpiry() {
        AppointmentEntity held = hold(ana, "HAIRCUT", "10:00");
        Instant at = NOW.plus(2, ChronoUnit.MINUTES);
        AppointmentEntity confirmed = booking.confirm(held.getId(), ana.getId(), at);
        assertThat(confirmed.getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(confirmed.getExpiresAt()).isNull();
        assertThat(confirmed.getConfirmedAt()).isEqualTo(at);
    }

    @Test
    void confirmingTwiceIsAHarmlessNoOp() {
        AppointmentEntity held = hold(ana, "HAIRCUT", "10:00");
        AppointmentEntity first = booking.confirm(held.getId(), ana.getId(), NOW.plus(1, ChronoUnit.MINUTES));
        AppointmentEntity second = booking.confirm(held.getId(), ana.getId(), NOW.plus(2, ChronoUnit.MINUTES));
        assertThat(second.getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(second.getConfirmedAt()).isEqualTo(first.getConfirmedAt());
    }

    @Test
    void confirmingAnExpiredHoldFailsAndTheSlotIsFreedEvenWhenTheJobAlreadySweptIt() {
        AppointmentEntity held = hold(ana, "HAIRCUT", "10:00");
        Instant late = NOW.plus(6, ChronoUnit.MINUTES);
        assertThatThrownBy(() -> booking.confirm(held.getId(), ana.getId(), late)).isInstanceOf(HoldExpiredException.class);
        assertThat(appointments.findById(held.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        // the same answer when it is already EXPIRED
        assertThatThrownBy(() -> booking.confirm(held.getId(), ana.getId(), late)).isInstanceOf(HoldExpiredException.class);
        // exactly at the expiry is already too late
        AppointmentEntity another = hold(ana, "HAIRCUT", "11:00");
        assertThatThrownBy(() -> booking.confirm(another.getId(), ana.getId(), another.getExpiresAt())).isInstanceOf(HoldExpiredException.class);
    }

    @Test
    void anotherCustomersAppointmentLooksNotFoundAndTheShopCanActOnAny() {
        AppointmentEntity held = hold(ana, "HAIRCUT", "10:00");
        CustomerEntity luis = customer("Luis");
        assertThatThrownBy(() -> booking.confirm(held.getId(), luis.getId(), NOW)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> booking.releaseHold(held.getId(), luis.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> booking.confirm(999_999L, ana.getId(), NOW)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(booking.findOwned(held.getId(), luis.getId())).isEmpty();
        assertThat(booking.findOwned(held.getId(), ana.getId())).isPresent();
        assertThat(booking.confirm(held.getId(), null, NOW.plus(1, ChronoUnit.MINUTES)).getStatus()).isEqualTo(AppointmentStatus.CONFIRMED); // the shop
    }

    @Test
    void aConfirmedAppointmentKeepsBlockingItsSlot() {
        confirmedAt(ana, "10:00");
        assertThatThrownBy(() -> booking.createHold(customer("Luis").getId(), "HAIRCUT", mx("10:00"), null, NOW.plus(1, ChronoUnit.HOURS))).isInstanceOf(SlotTakenException.class);
    }

    // =============================================================== release

    @Test
    void releasingAHoldFreesTheSlotAndRepeatingItIsHarmless() {
        AppointmentEntity held = hold(ana, "HAIRCUT", "10:00");
        assertThat(booking.releaseHold(held.getId(), ana.getId()).getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        assertThat(booking.releaseHold(held.getId(), ana.getId()).getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        hold(customer("Luis"), "HAIRCUT", "10:00"); // free again
    }

    @Test
    void aConfirmedAppointmentCannotBeReleased() {
        AppointmentEntity confirmed = confirmedAt(ana, "10:00");
        assertThatThrownBy(() -> booking.releaseHold(confirmed.getId(), ana.getId())).isInstanceOf(InvalidStatusTransitionException.class);
    }

    // =============================================================== cancel, complete, no-show (RN-21, RN-37)

    @Test
    void cancellingAConfirmedAppointmentFreesTheSlotWithNoCutoffForTheShop() {
        AppointmentEntity confirmed = confirmedAt(ana, "10:00");
        Instant tenMinutesBefore = mx("09:50");
        AppointmentEntity cancelled = booking.cancel(confirmed.getId(), null, tenMinutesBefore);
        assertThat(cancelled.getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(cancelled.getCancelledAt()).isEqualTo(tenMinutesBefore);
        assertThat(booking.createHold(customer("Luis").getId(), "HAIRCUT", mx("10:00"), null, NOW.plus(2, ChronoUnit.DAYS)).getStatus()).isEqualTo(AppointmentStatus.HELD);
    }

    @Test
    void onlyAConfirmedAppointmentCanBeCancelledAndOnlyOnce() {
        AppointmentEntity held = hold(ana, "HAIRCUT", "10:00");
        assertThatThrownBy(() -> booking.cancel(held.getId(), ana.getId(), NOW)).isInstanceOf(InvalidStatusTransitionException.class);
        AppointmentEntity confirmed = confirmedAt(ana, "11:00");
        booking.cancel(confirmed.getId(), ana.getId(), NOW);
        assertThatThrownBy(() -> booking.cancel(confirmed.getId(), ana.getId(), NOW)).isInstanceOf(InvalidStatusTransitionException.class);
        assertThatThrownBy(() -> booking.cancel(confirmed.getId(), customer("Luis").getId(), NOW)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void completedAndNoShowAreAllowedOnlyOnceTheAppointmentHasStarted() {
        AppointmentEntity first = confirmedAt(ana, "10:00");
        AppointmentEntity second = confirmedAt(ana, "11:00");
        assertThatThrownBy(() -> booking.markCompleted(first.getId(), null, mx("09:59"))).isInstanceOf(InvalidStatusTransitionException.class);
        assertThatThrownBy(() -> booking.markNoShow(second.getId(), null, mx("10:59"))).isInstanceOf(InvalidStatusTransitionException.class);
        assertThat(booking.markCompleted(first.getId(), null, mx("10:00")).getStatus()).isEqualTo(AppointmentStatus.COMPLETED);   // exactly at the start
        assertThat(booking.markNoShow(second.getId(), null, mx("11:30")).getStatus()).isEqualTo(AppointmentStatus.NO_SHOW);
        // final states are final
        assertThatThrownBy(() -> booking.markNoShow(first.getId(), null, mx("12:00"))).isInstanceOf(InvalidStatusTransitionException.class);
        assertThatThrownBy(() -> booking.cancel(second.getId(), null, mx("12:00"))).isInstanceOf(InvalidStatusTransitionException.class);
    }

    @Test
    void aHeldOrCancelledAppointmentCannotBeCompleted() {
        AppointmentEntity held = hold(ana, "HAIRCUT", "10:00");
        assertThatThrownBy(() -> booking.markCompleted(held.getId(), null, mx("11:00"))).isInstanceOf(InvalidStatusTransitionException.class);
    }

    // =============================================================== the expiry job (RN-22)

    @Test
    void theJobExpiresOnlyHoldsThatArePastTheirExpiry() {
        AppointmentEntity stale = hold(customer("Luis"), "HAIRCUT", "10:00");
        AppointmentEntity fresh = booking.createHold(customer("Pedro").getId(), "HAIRCUT", mx("12:00"), null, NOW.plus(4, ChronoUnit.MINUTES));
        AppointmentEntity confirmed = confirmedAt(customer("Rosa"), "14:00");

        int expired = booking.expireStaleHolds(NOW.plus(6, ChronoUnit.MINUTES)); // stale expired at +5, fresh at +9
        assertThat(expired).isEqualTo(1);
        assertThat(appointments.findById(stale.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        assertThat(appointments.findById(fresh.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.HELD);
        assertThat(appointments.findById(confirmed.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(booking.expireStaleHolds(NOW.plus(6, ChronoUnit.MINUTES))).isZero();  // idempotent
    }

    @Test
    void theScheduledJobRunsTheSweepWithTheRealClock() {
        // a hold whose expiry is already in the real past
        AppointmentEntity row = hold(ana, "HAIRCUT", "10:00");
        jdbc.update("update appointment set expires_at = now() - interval '1 minute' where appointment_id = ?", row.getId());
        new ExpireHoldsJob(booking).run();
        assertThat(appointments.findById(row.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
    }

    // =============================================================== queries

    @Test
    void aHoldCostsTheSameFewStatementsWithFiveOrSixtyOtherAppointments() throws Exception {
        hold(ana, "HAIRCUT", "10:00"); // warms the caches
        jdbc.update("delete from appointment");
        ServiceEntity haircut = services.findByCodeAndActiveTrue("HAIRCUT").orElseThrow();
        for (int i = 0; i < 5; i++) {
            insertCancelled(haircut, i);
        }
        CustomerEntity luis = customer("Luis");
        long few = countStatements(() -> hold(luis, "HAIRCUT", "16:00"));
        jdbc.update("delete from appointment");
        for (int i = 0; i < 60; i++) {
            insertCancelled(haircut, i);
        }
        CustomerEntity pedro = customer("Pedro");
        long many = countStatements(() -> hold(pedro, "HAIRCUT", "17:00"));
        assertThat(many).isEqualTo(few);
        assertThat(few).isLessThanOrEqualTo(14);
    }

    private void insertCancelled(ServiceEntity haircut, int i) {
        AppointmentEntity row = new AppointmentEntity();
        row.setCustomerId(ana.getId());
        row.setServiceId(haircut.getId());
        row.setStatus(AppointmentStatus.CANCELLED);
        row.setStartsAt(mx("10:00").plus(i * 30L, ChronoUnit.MINUTES));
        row.setEndsAt(row.getStartsAt().plus(30, ChronoUnit.MINUTES));
        row.setPriceCentsSnapshot(15_000);
        row.setDurationMinutesSnapshot((short) 30);
        row.setCustomerNameSnapshot("Ana");
        appointments.saveAndFlush(row);
    }

    @Test
    void everyBusinessErrorHasAStableStatusAndCode() {
        assertThat(new SlotTakenException().getStatus().value()).isEqualTo(409);
        assertThat(new SlotNotAvailableException().getStatus().value()).isEqualTo(422);
        assertThat(new HoldExpiredException().getStatus().value()).isEqualTo(410);
        assertThat(new ActiveLimitReachedException(2).getStatus().value()).isEqualTo(409);
        assertThat(new InvalidStatusTransitionException("A", "B").getStatus().value()).isEqualTo(409);
        assertThat(new CustomerNameRequiredException().getStatus().value()).isEqualTo(422);
        assertThat(List.of(new SlotTakenException(), new HoldExpiredException()).stream().map(BusinessException::getCode)).containsExactly("SLOT_TAKEN", "HOLD_EXPIRED");
        AtomicInteger unused = new AtomicInteger();
        assertThat(unused.get()).isZero();
    }
}

