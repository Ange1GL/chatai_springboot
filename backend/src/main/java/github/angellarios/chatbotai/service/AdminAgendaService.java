package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.request.CancelAppointmentRequest;
import github.angellarios.chatbotai.dto.request.CreateAppointmentRequest;
import github.angellarios.chatbotai.dto.request.CreateTimeBlockRequest;
import github.angellarios.chatbotai.dto.response.AgendaResponse;
import github.angellarios.chatbotai.dto.response.CreatedTimeBlockResponse;
import github.angellarios.chatbotai.dto.response.AppointmentResponse;
import github.angellarios.chatbotai.dto.response.CancellationReasonResponse;
import github.angellarios.chatbotai.dto.response.DayHoursResponse;
import github.angellarios.chatbotai.dto.response.TimeBlockResponse;
import github.angellarios.chatbotai.exception.BadRequestException;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.mapper.AppointmentMapper;
import github.angellarios.chatbotai.mapper.ScheduleMapper;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.CancellationReason;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.TimeBlockEntity;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.TimeBlockRepository;
import github.angellarios.chatbotai.service.conversation.Formats;
import github.angellarios.chatbotai.util.PhoneNumbers;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RN-51: what the owner sees and does about appointments. The agenda is built with THREE queries however many days it
 * covers (hours, appointments, blocks); each day is assembled in memory. Admin actions go through {@link BookingService}, so
 * the status rules (RN-21) are the same as for the bot, but without the customer's cut-off (RN-35): the shop can always cancel.
 */
@Service
public class AdminAgendaService {

    /** A week is the normal view; a month is the most. */
    static final int MAX_DAYS = 31;

    private final AppointmentRepository appointments;
    private final TimeBlockRepository blocks;
    private final ScheduleService schedule;
    private final BookingService booking;
    private final CustomerService customers;
    private final ShopService shop;
    private final AppointmentMapper appointmentMapper;
    private final ScheduleMapper scheduleMapper;
    private final Clock clock;

    public AdminAgendaService(AppointmentRepository appointments, TimeBlockRepository blocks, ScheduleService schedule, BookingService booking,
                              CustomerService customers, ShopService shop, AppointmentMapper appointmentMapper, ScheduleMapper scheduleMapper, Clock clock) {
        this.appointments = appointments;
        this.blocks = blocks;
        this.schedule = schedule;
        this.booking = booking;
        this.customers = customers;
        this.shop = shop;
        this.appointmentMapper = appointmentMapper;
        this.scheduleMapper = scheduleMapper;
        this.clock = clock;
    }

    /**
     * One day ({@code to} empty), a week, or up to 31 days, in the shop time zone. By default: confirmed, completed, no-show
     * and held-and-not-expired. Cancelled and expired ones only with {@code includeInactive}.
     */
    @Transactional(readOnly = true)
    public AgendaResponse agenda(LocalDate from, LocalDate to, boolean includeInactive) {
        LocalDate last = to == null ? from : to;
        if (last.isBefore(from)) {
            throw new BadRequestException("INVALID_RANGE", "'to' must not be before 'from'");
        }
        if (ChronoUnit.DAYS.between(from, last) + 1 > MAX_DAYS) {
            throw new BadRequestException("INVALID_RANGE", "The agenda covers at most " + MAX_DAYS + " days");
        }
        String timeZone = shop.get().timeZone();
        ZoneId zone = ZoneId.of(timeZone);
        Instant now = clock.instant();
        Instant rangeStart = from.atStartOfDay(zone).toInstant();
        Instant rangeEnd = last.plusDays(1).atStartOfDay(zone).toInstant();

        Map<Integer, DayHoursResponse> hoursByWeekday = new HashMap<>();
        schedule.listHours().forEach(h -> hoursByWeekday.put(h.weekday(), h));
        List<AppointmentEntity> rows = appointments.findInRange(rangeStart, rangeEnd).stream().filter(a -> includeInactive || isActive(a, now)).toList();
        List<TimeBlockEntity> blockRows = blocks.findOverlapping(rangeStart, rangeEnd);

        List<AgendaResponse.Day> days = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(last); date = date.plusDays(1)) {
            LocalDate day = date;
            Instant dayStart = day.atStartOfDay(zone).toInstant();
            Instant dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant();
            List<AppointmentResponse> listed = rows.stream()
                    .filter(a -> Formats.localParts(a.getStartsAt(), zone).date().equals(day))
                    .map(appointmentMapper::toResponse).toList();
            List<TimeBlockResponse> dayBlocks = blockRows.stream()
                    .filter(b -> b.getStartsAt().isBefore(dayEnd) && b.getEndsAt().isAfter(dayStart))
                    .map(scheduleMapper::toResponse).toList();
            days.add(new AgendaResponse.Day(day, hoursByWeekday.get(Formats.weekdayOf(day)), listed, dayBlocks, countsOf(listed)));
        }
        return new AgendaResponse(timeZone, days);
    }

    @Transactional(readOnly = true)
    public AppointmentResponse get(Long id) {
        return appointmentMapper.toResponse(appointments.findDetailedById(id).orElseThrow(() -> new ResourceNotFoundException("Appointment")));
    }

    /**
     * The shop books for a customer who came in or called: finds the customer by phone (or creates them with this name),
     * holds the slot and confirms it in the same transaction. The rules are the bot's (a real free slot, the lead time, the
     * limit of active appointments, the blacklist), so a refusal is the same error the bot would get. Nobody is messaged.
     */
    @Transactional
    public AppointmentResponse create(CreateAppointmentRequest request) {
        String phone = PhoneNumbers.canonical(request.phone()).orElseThrow(() -> new BadRequestException("INVALID_PHONE", "Enter a valid phone number"));
        CustomerEntity customer = customers.upsertFromWhatsApp(phone, request.name());
        Instant now = clock.instant();
        Long id = booking.createHold(customer.getId(), request.serviceCode(), request.startsAt().toInstant(), request.name(), now).getId();
        booking.confirm(id, customer.getId(), now);
        return get(id);
    }

    /** CONFIRMED to COMPLETED, only once the appointment has started. */
    @Transactional
    public AppointmentResponse complete(Long id) {
        booking.markCompleted(id, null);
        return get(id);
    }

    /** CONFIRMED to NO_SHOW, only once the appointment has started. */
    @Transactional
    public AppointmentResponse noShow(Long id) {
        booking.markNoShow(id, null).setCancelReason(CancellationReason.CUSTOMER_NO_SHOW);
        return get(id);
    }

    /**
     * RN-37, RN-56: the shop cancels with no cut-off and the slot is free at once. The customer is NOT messaged (see the
     * plan). The reason CUSTOMER_NO_SHOW is a no-show (only once the appointment has started); any other reason
     * cancels. The reason and the note are internal.
     */
    @Transactional
    public AppointmentResponse cancel(Long id, CancelAppointmentRequest request) {
        AppointmentEntity row = request.reason() == CancellationReason.CUSTOMER_NO_SHOW ? booking.markNoShow(id, null) : booking.cancel(id, null);
        row.setCancelReason(request.reason());
        row.setCancelNote(request.note() == null || request.note().isBlank() ? null : request.note().trim());
        return get(id);
    }

    /** RN-56: the list the admin screen shows, in order. */
    public List<CancellationReasonResponse> cancellationReasons() {
        return Arrays.stream(CancellationReason.values()).map(r -> new CancellationReasonResponse(r.name(), r.label())).toList();
    }

    /**
     * Creates a manual block and reports the appointments it overlaps. The block is created anyway: the admin decides
     * whether to cancel them (and must then tell the customers, see the plan).
     */
    @Transactional
    public CreatedTimeBlockResponse createBlock(CreateTimeBlockRequest request) {
        TimeBlockResponse block = schedule.createBlock(request);
        return new CreatedTimeBlockResponse(block.id(), block.startsAt(), block.endsAt(), block.reason(), affectedBy(block.startsAt(), block.endsAt()));
    }

    /** Appointments (confirmed, or held and not expired) that overlap [from, to): what a new manual block would disturb. */
    @Transactional(readOnly = true)
    public List<AppointmentResponse> affectedBy(Instant from, Instant to) {
        Instant now = clock.instant();
        return appointments.findInRange(from, to).stream().filter(a -> isActive(a, now)
                && (a.getStatus() == AppointmentStatus.CONFIRMED || a.getStatus() == AppointmentStatus.HELD))
                .map(appointmentMapper::toResponse).toList();
    }

    /** Confirmed, completed, no-show, or held and not yet expired. */
    private static boolean isActive(AppointmentEntity a, Instant now) {
        return switch (a.getStatus()) {
            case CONFIRMED, COMPLETED, NO_SHOW -> true;
            case HELD -> a.getExpiresAt() != null && a.getExpiresAt().isAfter(now);
            case CANCELLED, EXPIRED -> false;
        };
    }

    private static Map<String, Integer> countsOf(List<AppointmentResponse> listed) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        EnumMap<AppointmentStatus, Integer> byStatus = new EnumMap<>(AppointmentStatus.class);
        listed.forEach(a -> byStatus.merge(AppointmentStatus.valueOf(a.status()), 1, Integer::sum));
        byStatus.forEach((status, n) -> counts.put(status.name(), n));
        return counts;
    }
}
