package github.angellarios.chatbotai.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import github.angellarios.chatbotai.TestcontainersConfig;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.ServiceEntity;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * RN-23, against the real database: the exclusion constraint is the only thing preventing double bookings,
 * so it is tested with real transactions, including 20 attempts at the same moment.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class AppointmentConstraintTest {

    private static final Instant TEN = Instant.parse("2030-03-04T16:00:00Z"); // a future 10:00 in Mexico City

    @Autowired
    AppointmentRepository appointments;
    @Autowired
    CustomerRepository customers;
    @Autowired
    ServiceRepository services;
    @Autowired
    JdbcTemplate jdbc;

    CustomerEntity customer;
    ServiceEntity haircut;

    @BeforeEach
    void freshData() {
        jdbc.execute("truncate table appointment, customer, service restart identity cascade");
        customer = new CustomerEntity();
        customer.setWaNumber("5215512345678");
        customer.setName("Ana");
        customer = customers.save(customer);

        haircut = new ServiceEntity();
        haircut.setCode("HAIRCUT");
        haircut.setName("Corte");
        haircut.setPriceCents(15_000);
        haircut.setDurationMinutes((short) 30);
        haircut = services.save(haircut);
    }

    AppointmentEntity appointment(Instant startsAt, int minutes, AppointmentStatus status) {
        AppointmentEntity row = new AppointmentEntity();
        row.setCustomerId(customer.getId());
        row.setServiceId(haircut.getId());
        row.setStatus(status);
        row.setStartsAt(startsAt);
        row.setEndsAt(startsAt.plus(minutes, ChronoUnit.MINUTES));
        row.setExpiresAt(status == AppointmentStatus.HELD ? Instant.now().plus(5, ChronoUnit.MINUTES) : null);
        row.setPriceCentsSnapshot(haircut.getPriceCents());
        row.setDurationMinutesSnapshot(haircut.getDurationMinutes());
        row.setCustomerNameSnapshot("Ana");
        return row;
    }

    static String sqlState(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    @Test
    void anOverlappingConfirmedAppointmentIsRejectedWithExclusionViolation() {
        appointments.saveAndFlush(appointment(TEN, 30, AppointmentStatus.CONFIRMED));

        assertThatThrownBy(() -> appointments.saveAndFlush(appointment(TEN.plus(15, ChronoUnit.MINUTES), 30, AppointmentStatus.HELD)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("23P01"));
    }

    @Test
    void backToBackAppointmentsAreFine() {
        appointments.saveAndFlush(appointment(TEN, 30, AppointmentStatus.CONFIRMED));
        appointments.saveAndFlush(appointment(TEN.plus(30, ChronoUnit.MINUTES), 30, AppointmentStatus.CONFIRMED));
        appointments.saveAndFlush(appointment(TEN.minus(30, ChronoUnit.MINUTES), 30, AppointmentStatus.CONFIRMED));
        assertThat(appointments.count()).isEqualTo(3);
    }

    @Test
    void aCancelledOrExpiredAppointmentDoesNotOccupyTheSlot() {
        appointments.saveAndFlush(appointment(TEN, 30, AppointmentStatus.CANCELLED));
        appointments.saveAndFlush(appointment(TEN, 30, AppointmentStatus.EXPIRED));
        appointments.saveAndFlush(appointment(TEN, 30, AppointmentStatus.CONFIRMED));
        assertThat(appointments.count()).isEqualTo(3);
    }

    @Test
    void twentySimultaneousAttemptsAtTheSameSlotLeaveExactlyOne() throws Exception {
        int attempts = 20;
        AtomicInteger won = new AtomicInteger();
        List<String> failures = new java.util.concurrent.CopyOnWriteArrayList<>();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        appointments.saveAndFlush(appointment(TEN, 30, AppointmentStatus.HELD));
                        won.incrementAndGet();
                    } catch (DataIntegrityViolationException e) {
                        failures.add(sqlState(e));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertThat(won.get()).isEqualTo(1);
        assertThat(failures).hasSize(attempts - 1).allMatch("23P01"::equals);
        assertThat(appointments.count()).isEqualTo(1);
    }

    @Test
    void partiallyOverlappingAttemptsAlsoLeaveOnlyCompatibleOnes() throws Exception {
        // starts every 10 minutes for 30 minutes: 10:00, 10:10, 10:20 ... only non-overlapping ones can coexist
        int attempts = 12;
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                Instant at = TEN.plus(i * 10L, ChronoUnit.MINUTES);
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        appointments.saveAndFlush(appointment(at, 30, AppointmentStatus.CONFIRMED));
                    } catch (DataIntegrityViolationException | CannotAcquireLockException ignored) {
                        // lost the race, overlapped a winner, or was the victim of a deadlock between two
                        // overlapping inserts (40P01). BookingService will take an advisory lock and map both to
                        // SlotTakenException; at repository level they are all "this attempt lost".
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        List<AppointmentEntity> saved = appointments.findAll().stream()
                .sorted(java.util.Comparator.comparing(AppointmentEntity::getStartsAt)).toList();
        assertThat(saved).isNotEmpty();
        for (int i = 1; i < saved.size(); i++) {
            assertThat(saved.get(i).getStartsAt()).isAfterOrEqualTo(saved.get(i - 1).getEndsAt());
        }
    }

    @Test
    void checkConstraintsRejectBadRows() {
        assertThatThrownBy(() -> appointments.saveAndFlush(appointment(TEN, -30, AppointmentStatus.CONFIRMED)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("23514"));

        AppointmentEntity heldWithoutExpiry = appointment(TEN, 30, AppointmentStatus.HELD);
        heldWithoutExpiry.setExpiresAt(null);
        assertThatThrownBy(() -> appointments.saveAndFlush(heldWithoutExpiry))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("23514"));
    }

    @Test
    void anUnknownCustomerIsRejectedByTheForeignKey() {
        AppointmentEntity orphan = appointment(TEN, 30, AppointmentStatus.CONFIRMED);
        orphan.setCustomerId(999_999L);
        assertThatThrownBy(() -> appointments.saveAndFlush(orphan))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("23503"));
    }

    @Test
    void theAgendaQueryLoadsCustomerAndServiceTogether() {
        appointments.saveAndFlush(appointment(TEN, 30, AppointmentStatus.CONFIRMED));
        appointments.saveAndFlush(appointment(TEN.plus(30, ChronoUnit.MINUTES), 30, AppointmentStatus.CONFIRMED));

        List<AppointmentEntity> day = appointments.findInRange(TEN.minus(1, ChronoUnit.HOURS), TEN.plus(2, ChronoUnit.HOURS));

        assertThat(day).hasSize(2);
        assertThat(day).allSatisfy(a -> {
            assertThat(Hibernate.isInitialized(a.getCustomer())).isTrue();
            assertThat(Hibernate.isInitialized(a.getService())).isTrue();
            assertThat(a.getCustomer().getName()).isEqualTo("Ana");
        });
        assertThat(day.getFirst().getStartsAt()).isBefore(day.getLast().getStartsAt());
    }

    @Test
    void theDatabaseFillsCreatedAtAndStatusIsStoredAsText() {
        AppointmentEntity saved = appointments.saveAndFlush(appointment(TEN, 30, AppointmentStatus.CONFIRMED));
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(jdbc.queryForObject("select status from appointment where appointment_id = ?", String.class, saved.getId()))
                .isEqualTo("CONFIRMED");
        assertThat(customers.findById(customer.getId()).orElseThrow().getCreatedAt()).isNotNull();
    }
}
