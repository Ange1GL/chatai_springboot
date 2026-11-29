package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.response.ShopSettingsResponse;
import github.angellarios.chatbotai.exception.ActiveLimitReachedException;
import github.angellarios.chatbotai.exception.ChangeTooLateException;
import github.angellarios.chatbotai.exception.CustomerBlockedException;
import github.angellarios.chatbotai.exception.CustomerNameRequiredException;
import github.angellarios.chatbotai.exception.HoldExpiredException;
import github.angellarios.chatbotai.exception.InvalidStatusTransitionException;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.exception.SlotNotAvailableException;
import github.angellarios.chatbotai.exception.SlotTakenException;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.service.availability.StartCheck;
import github.angellarios.chatbotai.util.PgErrors;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RN-21..RN-26. The database is the only judge of overlaps: this service inserts and translates the exclusion
 * violation; it never relies on "SELECT then INSERT" for that. It never calls the AI or WhatsApp, and every
 * transaction is short (RN-23).
 *
 * <p>Methods that take a {@code customerId} are the ones the bot calls: the id comes from the conversation,
 * never from the model (RN-28), and another customer's appointment looks "not found". Passing {@code null}
 * is the shop (admin) acting on any appointment. Every method has a twin that takes {@code now} explicitly, so
 * tests control the clock.
 *
 * <p>Every public method carries its own {@code @Transactional}: the twin without {@code now} calls the other one on
 * {@code this}, which bypasses Spring's proxy, so it cannot rely on the annotation of the method it delegates to.
 */
@Service
public class BookingService {

    private final AppointmentRepository appointments;
    private final CustomerRepository customers;
    private final AvailabilityService availability;
    private final ShopService shop;
    private final BlacklistService blacklist;
    private final Clock clock;

    public BookingService(AppointmentRepository appointments, CustomerRepository customers, AvailabilityService availability,
                          ShopService shop, BlacklistService blacklist, Clock clock) {
        this.appointments = appointments;
        this.customers = customers;
        this.availability = availability;
        this.shop = shop;
        this.blacklist = blacklist;
        this.clock = clock;
    }

    @Transactional
    public AppointmentEntity createHold(Long customerId, String serviceCode, Instant startsAt, String customerName) {
        return createHold(customerId, serviceCode, startsAt, customerName, clock.instant());
    }

    /**
     * Reserves a slot for {@code holdMinutes} (RN-22). Throws SlotNotAvailableException (not a real slot),
     * SlotTakenException (RN-24), ActiveLimitReachedException (RN-26) or CustomerNameRequiredException (RN-08).
     *
     * @param customerName falls back to the customer's stored name (RN-08)
     */
    @Transactional
    public AppointmentEntity createHold(Long customerId, String serviceCode, Instant startsAt, String customerName, Instant now) {
        return createHold(customerId, serviceCode, startsAt, customerName, now, null);
    }

    /**
     * RN-36: the same hold, for a customer who is moving {@code movingAppointmentId}: that appointment does not count
     * against the limit of active appointments, and it still occupies its own time, so the new time cannot overlap it.
     */
    @Transactional
    public AppointmentEntity createHold(Long customerId, String serviceCode, Instant startsAt, String customerName, Instant now, Long movingAppointmentId) {
        CustomerEntity customer = customers.findById(customerId).orElseThrow(() -> new ResourceNotFoundException("Customer"));
        // RN-43: re-checked here, so someone blocked in the middle of a conversation cannot book
        if (blacklist.isBlocked(customer.getWaNumber())) {
            throw new CustomerBlockedException();
        }
        ShopSettingsResponse settings = shop.get();

        // The critical section: one agenda, one customer at a time. Everything below sees every committed booking.
        appointments.lockCustomer(String.valueOf(customerId));
        appointments.lockAgenda();

        StartCheck check = availability.checkStart(serviceCode, startsAt, now);
        if (!(check instanceof StartCheck.Ok ok)) {
            throw check instanceof StartCheck.Taken ? new SlotTakenException() : new SlotNotAvailableException();
        }

        String name = firstNonBlank(customerName, customer.getName());
        if (name == null) {
            throw new CustomerNameRequiredException();
        }
        long active = movingAppointmentId == null ? appointments.countActive(customerId, now) : appointments.countActiveExcluding(customerId, now, movingAppointmentId);
        if (active >= settings.maxActiveAppointments()) {
            throw new ActiveLimitReachedException(settings.maxActiveAppointments());
        }
        // an expired hold would otherwise still occupy the exclusion constraint (RN-22)
        appointments.expireStaleHoldsOverlapping(ok.slot().startsAt(), ok.slot().endsAt(), now);

        AppointmentEntity hold = new AppointmentEntity();
        hold.setCustomerId(customerId);
        hold.setServiceId(ok.service().getId());
        hold.setStatus(AppointmentStatus.HELD);
        hold.setStartsAt(ok.slot().startsAt());
        hold.setEndsAt(ok.slot().endsAt());
        hold.setExpiresAt(now.plus(Duration.ofMinutes(settings.holdMinutes())));
        // RN-04: snapshot, so later catalog changes never alter this appointment
        hold.setPriceCentsSnapshot(ok.service().getPriceCents());
        hold.setCurrencySnapshot(ok.service().getCurrency());
        hold.setDurationMinutesSnapshot(ok.service().getDurationMinutes());
        hold.setCustomerNameSnapshot(name);
        try {
            return appointments.saveAndFlush(hold);
        } catch (DataIntegrityViolationException | CannotAcquireLockException e) {
            // RN-24: the first INSERT won. A deadlock means Postgres aborted us because of a concurrent booking
            // of an overlapping time: for the customer that is the same answer, "taken".
            if (PgErrors.hasState(e, PgErrors.EXCLUSION_VIOLATION) || PgErrors.hasState(e, PgErrors.DEADLOCK_DETECTED)) {
                throw new SlotTakenException();
            }
            throw e;
        }
    }

    @Transactional(noRollbackFor = HoldExpiredException.class)
    public AppointmentEntity confirm(Long appointmentId, Long customerId) {
        return confirm(appointmentId, customerId, clock.instant());
    }

    /**
     * RN-09, RN-22: HELD to CONFIRMED in one guarded UPDATE. Confirming twice is a no-op, so a repeated message
     * cannot break anything. An expired hold throws HoldExpiredException (the sweep is kept: housekeeping).
     */
    @Transactional(noRollbackFor = HoldExpiredException.class)
    public AppointmentEntity confirm(Long appointmentId, Long customerId, Instant now) {
        AppointmentEntity before = requireOwned(appointmentId, customerId);
        // RN-43: a customer blocked after holding a slot cannot complete the booking; the hold is left to expire.
        // Appointments that are already confirmed are not touched (confirming again stays a no-op).
        if (before.getStatus() == AppointmentStatus.HELD) {
            CustomerEntity owner = customers.findById(before.getCustomerId()).orElse(null);
            if (owner != null && blacklist.isBlocked(owner.getWaNumber())) {
                throw new CustomerBlockedException();
            }
        }
        if (appointments.confirmHold(appointmentId, now) == 1) {
            return reload(appointmentId);
        }
        AppointmentEntity current = requireOwned(appointmentId, customerId);
        switch (current.getStatus()) {
            case CONFIRMED -> {
                return current; // already confirmed: idempotent
            }
            case HELD -> { // past its expiry
                appointments.transition(appointmentId, AppointmentStatus.HELD, AppointmentStatus.EXPIRED);
                throw new HoldExpiredException();
            }
            case EXPIRED -> throw new HoldExpiredException(); // already swept by the job
            default -> throw new InvalidStatusTransitionException(current.getStatus().name(), AppointmentStatus.CONFIRMED.name());
        }
    }

    /** The customer changed their mind before confirming: free the slot now (HELD to EXPIRED). */
    @Transactional
    public AppointmentEntity releaseHold(Long appointmentId, Long customerId) {
        requireOwned(appointmentId, customerId);
        if (appointments.transition(appointmentId, AppointmentStatus.HELD, AppointmentStatus.EXPIRED) == 1) {
            return reload(appointmentId);
        }
        AppointmentEntity current = requireOwned(appointmentId, customerId);
        if (current.getStatus() == AppointmentStatus.EXPIRED) {
            return current; // already released or expired
        }
        throw new InvalidStatusTransitionException(current.getStatus().name(), AppointmentStatus.EXPIRED.name());
    }

    @Transactional
    public AppointmentEntity cancel(Long appointmentId, Long customerId) {
        return cancel(appointmentId, customerId, clock.instant());
    }

    /**
     * RN-37: CONFIRMED to CANCELLED, freeing the slot immediately. This is the shop's cancellation with no
     * cut-off; the customer's own cancellation (RN-35, with the cut-off) is {@link #cancelByCustomer}.
     */
    @Transactional
    public AppointmentEntity cancel(Long appointmentId, Long customerId, Instant now) {
        requireOwned(appointmentId, customerId);
        if (appointments.cancelConfirmed(appointmentId, now) == 1) {
            return reload(appointmentId);
        }
        throw new InvalidStatusTransitionException(requireOwned(appointmentId, customerId).getStatus().name(), AppointmentStatus.CANCELLED.name());
    }

    // ------------------------------------------------------------------ the customer's own appointments (RN-35, RN-36)

    /** The customer's confirmed appointments that have not ended, soonest first, with the service loaded. */
    @Transactional(readOnly = true)
    public List<AppointmentEntity> upcoming(Long customerId, Instant now) {
        return appointments.findUpcomingConfirmed(customerId, now);
    }

    @Transactional(readOnly = true)
    public boolean hasUpcoming(Long customerId, Instant now) {
        return appointments.hasUpcomingConfirmed(customerId, now);
    }

    /** RN-35: whether the customer can still cancel or move this appointment (the cut-off is in the shop settings). */
    @Transactional(readOnly = true)
    public boolean customerMayChange(AppointmentEntity appointment, Instant now) {
        return isBeforeCutoff(appointment, now, shop.get().cancellationMinHours());
    }

    /**
     * RN-35, RN-37: the customer cancels their own CONFIRMED appointment, up to the configured hours before it starts.
     * Later than that only the shop can ({@link #cancel}).
     */
    @Transactional
    public AppointmentEntity cancelByCustomer(Long appointmentId, Long customerId, Instant now) {
        AppointmentEntity row = requireOwned(appointmentId, customerId);
        int minHours = shop.get().cancellationMinHours();
        if (row.getStatus() == AppointmentStatus.CONFIRMED && !isBeforeCutoff(row, now, minHours)) {
            throw new ChangeTooLateException(minHours);
        }
        if (appointments.cancelConfirmed(appointmentId, now) == 1) {
            return reload(appointmentId);
        }
        throw new InvalidStatusTransitionException(requireOwned(appointmentId, customerId).getStatus().name(), AppointmentStatus.CANCELLED.name());
    }

    /**
     * RN-36: confirms the new time and cancels the old appointment in ONE transaction. If anything fails nothing changes, so
     * the customer never ends up with no appointment. The new hold must be for the same service and not expired, and the
     * old appointment must still be confirmed and before the cut-off (RN-35).
     */
    @Transactional(noRollbackFor = HoldExpiredException.class)
    public AppointmentEntity reschedule(Long oldAppointmentId, Long newHoldId, Long customerId, Instant now) {
        AppointmentEntity old = requireOwned(oldAppointmentId, customerId);
        AppointmentEntity hold = requireOwned(newHoldId, customerId);
        if (old.getStatus() != AppointmentStatus.CONFIRMED || !old.getServiceId().equals(hold.getServiceId())) {
            throw new InvalidStatusTransitionException(old.getStatus().name(), "RESCHEDULED");
        }
        int minHours = shop.get().cancellationMinHours();
        if (!isBeforeCutoff(old, now, minHours)) {
            throw new ChangeTooLateException(minHours);
        }
        CustomerEntity owner = customers.findById(customerId).orElseThrow(() -> new ResourceNotFoundException("Customer"));
        if (blacklist.isBlocked(owner.getWaNumber())) {
            throw new CustomerBlockedException();
        }
        if (appointments.confirmHold(newHoldId, now) != 1) {
            throw new HoldExpiredException();
        }
        if (appointments.cancelConfirmed(oldAppointmentId, now) != 1) {
            // someone (the shop) cancelled it a moment ago: undo the confirmation of the new time with the rollback
            throw new InvalidStatusTransitionException(requireOwned(oldAppointmentId, customerId).getStatus().name(), AppointmentStatus.CANCELLED.name());
        }
        return reload(newHoldId);
    }

    private static boolean isBeforeCutoff(AppointmentEntity appointment, Instant now, int minHours) {
        return !appointment.getStartsAt().isBefore(now.plus(Duration.ofHours(minHours)));
    }

    @Transactional
    public AppointmentEntity markCompleted(Long appointmentId, Long customerId) {
        return markCompleted(appointmentId, customerId, clock.instant());
    }

    /** CONFIRMED to COMPLETED. Only once the appointment has started. */
    @Transactional
    public AppointmentEntity markCompleted(Long appointmentId, Long customerId, Instant now) {
        return finish(appointmentId, customerId, AppointmentStatus.COMPLETED, now);
    }

    @Transactional
    public AppointmentEntity markNoShow(Long appointmentId, Long customerId) {
        return markNoShow(appointmentId, customerId, clock.instant());
    }

    /** CONFIRMED to NO_SHOW. Only once the appointment has started. */
    @Transactional
    public AppointmentEntity markNoShow(Long appointmentId, Long customerId, Instant now) {
        return finish(appointmentId, customerId, AppointmentStatus.NO_SHOW, now);
    }

    /** The appointment, only if it belongs to this customer (what the bot may read about). */
    @Transactional(readOnly = true)
    public Optional<AppointmentEntity> findOwned(Long appointmentId, Long customerId) {
        return appointments.findById(appointmentId).filter(a -> a.getCustomerId().equals(customerId));
    }

    @Transactional
    public int expireStaleHolds() {
        return expireStaleHolds(clock.instant());
    }

    /** The every-minute job (RN-22). Returns how many holds were expired. */
    @Transactional
    public int expireStaleHolds(Instant now) {
        return appointments.expireStaleHolds(now);
    }

    private AppointmentEntity finish(Long appointmentId, Long customerId, AppointmentStatus to, Instant now) {
        requireOwned(appointmentId, customerId);
        if (appointments.finish(appointmentId, to, now) == 1) {
            return reload(appointmentId);
        }
        AppointmentEntity current = requireOwned(appointmentId, customerId);
        String from = current.getStatus() == AppointmentStatus.CONFIRMED ? "CONFIRMED (not started yet)" : current.getStatus().name();
        throw new InvalidStatusTransitionException(from, to.name());
    }

    private AppointmentEntity reload(Long appointmentId) {
        return appointments.findById(appointmentId).orElseThrow(() -> new ResourceNotFoundException("Appointment"));
    }

    /** Loads the appointment, hiding ones that belong to another customer as "not found". */
    private AppointmentEntity requireOwned(Long appointmentId, Long customerId) {
        AppointmentEntity row = appointments.findById(appointmentId).orElseThrow(() -> new ResourceNotFoundException("Appointment"));
        if (customerId != null && !row.getCustomerId().equals(customerId)) {
            throw new ResourceNotFoundException("Appointment");
        }
        return row;
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first.trim();
        }
        return second != null && !second.isBlank() ? second.trim() : null;
    }
}


