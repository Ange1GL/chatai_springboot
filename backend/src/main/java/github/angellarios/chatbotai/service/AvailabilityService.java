package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.response.AvailabilityResponse;
import github.angellarios.chatbotai.dto.response.DayHoursResponse;
import github.angellarios.chatbotai.dto.response.ShopSettingsResponse;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.model.ServiceEntity;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.service.availability.BusyInterval;
import github.angellarios.chatbotai.service.availability.OpeningHours;
import github.angellarios.chatbotai.service.availability.Slot;
import github.angellarios.chatbotai.service.availability.SlotCalculator;
import github.angellarios.chatbotai.service.availability.SlotRequest;
import github.angellarios.chatbotai.service.availability.StartCheck;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrates the I/O around the pure calculation in {@link SlotCalculator} (RN-14..RN-20). The number of
 * queries does not depend on the number of slots: settings are cached, the service and the hours are one row
 * each, and the day's busy time is a single query.
 */
@Service
public class AvailabilityService {

    private static final Duration PADDING = Duration.ofDays(1);

    private final ShopService shop;
    private final CatalogService catalog;
    private final ScheduleService schedule;
    private final AppointmentRepository appointments;
    private final Clock clock;

    public AvailabilityService(ShopService shop, CatalogService catalog, ScheduleService schedule,
                               AppointmentRepository appointments, Clock clock) {
        this.shop = shop;
        this.catalog = catalog;
        this.schedule = schedule;
        this.appointments = appointments;
        this.clock = clock;
    }

    /** What the admin sees: the slots the bot would offer for a service on a local day. */
    @Transactional(readOnly = true)
    public AvailabilityResponse describe(String serviceCode, LocalDate date) {
        List<Slot> slots = getSlots(serviceCode, date, clock.instant());
        return new AvailabilityResponse(
                date.toString(),
                serviceCode,
                shop.get().timeZone(),
                slots.stream().map(s -> new AvailabilityResponse.SlotResponse(s.startsAt(), s.time().toString())).toList());
    }

    /**
     * Free start times for a service on a local calendar day (in the shop time zone). {@code now} is a
     * parameter so callers and tests control the clock.
     */
    @Transactional(readOnly = true)
    public List<Slot> getSlots(String serviceCode, LocalDate date, Instant now) {
        Loaded loaded = load(serviceCode, date, now);
        return loaded.request() == null ? List.of() : SlotCalculator.compute(loaded.request());
    }

    /**
     * Checks one exact start time. First without busy time (is it a real slot?), then with it (is it free?).
     * The database exclusion constraint stays the final judge of overlaps (RN-23); this check only gives a
     * precise answer and honors the buffer (RN-19), which the constraint does not know about.
     */
    @Transactional(readOnly = true)
    public StartCheck checkStart(String serviceCode, Instant startsAt, Instant now) {
        ZoneId zone = ZoneId.of(shop.get().timeZone());
        LocalDate date = startsAt.atZone(zone).toLocalDate();
        Loaded loaded = load(serviceCode, date, now);
        if (loaded.request() == null) {
            return new StartCheck.Invalid();
        }
        if (SlotCalculator.compute(loaded.request().withBusy(List.of())).stream().noneMatch(s -> s.startsAt().equals(startsAt))) {
            return new StartCheck.Invalid();
        }
        return SlotCalculator.compute(loaded.request()).stream()
                .filter(s -> s.startsAt().equals(startsAt))
                .findFirst()
                .<StartCheck>map(slot -> new StartCheck.Ok(loaded.service(), slot))
                .orElseGet(StartCheck.Taken::new);
    }

    /**
     * Which of the next {@code count} days (starting at {@code from}) still have a free start time for the service, in
     * order. ONE busy-time query for the whole range, then the pure calculation per day: the cost does not grow with the
     * number of days. This is what the day menu of the conversation shows.
     */
    @Transactional(readOnly = true)
    public List<LocalDate> daysWithSlots(String serviceCode, LocalDate from, int count, Instant now) {
        ShopSettingsResponse settings = shop.get();
        ServiceEntity service = catalog.findActiveByCode(serviceCode).orElseThrow(() -> new ResourceNotFoundException("Service"));
        ZoneId zone = ZoneId.of(settings.timeZone());

        java.util.Map<Integer, DayHoursResponse> hoursByWeekday = new java.util.HashMap<>();
        schedule.listHours().forEach(h -> hoursByWeekday.put(h.weekday(), h));

        Instant rangeStart = SlotCalculator.dayRange(from, zone)[0];
        Instant rangeEnd = SlotCalculator.dayRange(from.plusDays(count - 1L), zone)[1];
        List<BusyInterval> busy = busyBetween(rangeStart.minus(PADDING), rangeEnd.plus(PADDING), now);

        List<LocalDate> days = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            LocalDate date = from.plusDays(i);
            DayHoursResponse day = hoursByWeekday.get((int) weekdayIndex(date)); // int, not short: the map is keyed by Integer
            if (day != null && !SlotCalculator.compute(requestFor(date, zone, day, service, settings, now, busy)).isEmpty()) {
                days.add(date);
            }
        }
        return days;
    }
    /** Loads everything for one day. {@code request} is null when the shop is closed that weekday. */
    private Loaded load(String serviceCode, LocalDate date, Instant now) {
        ShopSettingsResponse settings = shop.get();
        ServiceEntity service = catalog.findActiveByCode(serviceCode).orElseThrow(() -> new ResourceNotFoundException("Service"));
        ZoneId zone = ZoneId.of(settings.timeZone());

        DayHoursResponse day = schedule.findHours(weekdayIndex(date)).orElse(null);
        if (day == null) {
            return new Loaded(null, service);
        }

        // One day of padding on each side covers appointments next to midnight (and the buffer).
        Instant[] range = SlotCalculator.dayRange(date, zone);
        List<BusyInterval> busy = busyBetween(range[0].minus(PADDING), range[1].plus(PADDING), now);
        return new Loaded(requestFor(date, zone, day, service, settings, now, busy), service);
    }

    private List<BusyInterval> busyBetween(Instant from, Instant to, Instant now) {
        return appointments.findBusy(from, to, now).stream()
                .map(row -> new BusyInterval(BusyInterval.Kind.valueOf(row.getKind()), row.getStartsAt(), row.getEndsAt()))
                .toList();
    }

    private static SlotRequest requestFor(LocalDate date, ZoneId zone, DayHoursResponse day, ServiceEntity service,
                                          ShopSettingsResponse settings, Instant now, List<BusyInterval> busy) {
        return new SlotRequest(
                date,
                zone,
                new OpeningHours(time(day.opensAt()), time(day.closesAt()), time(day.breakStartsAt()), time(day.breakEndsAt())),
                service.getDurationMinutes(),
                settings.slotGridMinutes(),
                settings.bufferMinutes(),
                settings.minLeadMinutes(),
                settings.maxWindowDays(),
                now,
                busy);
    }

    /** 0 = Sunday .. 6 = Saturday, the way the opening hours are stored. */
    private static short weekdayIndex(LocalDate date) {
        return (short) (date.getDayOfWeek() == DayOfWeek.SUNDAY ? 0 : date.getDayOfWeek().getValue());
    }

    private static LocalTime time(String hhmm) {
        return hhmm == null ? null : LocalTime.parse(hhmm);
    }

    private record Loaded(SlotRequest request, ServiceEntity service) {
    }
}

