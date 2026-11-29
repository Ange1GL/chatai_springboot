package github.angellarios.chatbotai.service.availability;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Pure slot calculation (RN-14..RN-20). No I/O, no Spring, no clock: everything comes in as arguments, so it
 * is trivial to test.
 */
public final class SlotCalculator {

    private SlotCalculator() {
    }

    /**
     * All start times where the whole service fits (RN-16):
     * <ul>
     *   <li>on the grid, counted from opening time (RN-15);</li>
     *   <li>{@code [start, start + duration)} inside opening hours and outside the break;</li>
     *   <li>not overlapping a busy interval (appointments padded by the buffer, RN-19);</li>
     *   <li>at least {@code minLeadMinutes} from now (RN-17) and at most {@code maxWindowDays} ahead (RN-18).</li>
     * </ul>
     */
    public static List<Slot> compute(SlotRequest request) {
        OpeningHours hours = request.hours();
        if (hours == null || request.durationMinutes() <= 0 || request.gridMinutes() <= 0) {
            return List.of();
        }

        int opens = minutesOf(hours.opensAt());
        int closes = minutesOf(hours.closesAt());
        Instant earliest = request.now().plus(Duration.ofMinutes(request.minLeadMinutes()));
        Instant latest = request.now().plus(Duration.ofDays(request.maxWindowDays()));
        ZoneId zone = request.zone();

        // Pad appointments once, instead of for every candidate slot.
        List<Instant[]> blocked = new ArrayList<>(request.busy().size());
        for (BusyInterval interval : request.busy()) {
            Duration pad = interval.kind() == BusyInterval.Kind.APPOINTMENT ? Duration.ofMinutes(request.bufferMinutes()) : Duration.ZERO;
            blocked.add(new Instant[] {interval.startsAt().minus(pad), interval.endsAt().plus(pad)});
        }

        List<Slot> slots = new ArrayList<>();
        for (int minute = opens; minute + request.durationMinutes() <= closes; minute += request.gridMinutes()) {
            if (hours.hasBreak() && overlaps(minute, minute + request.durationMinutes(), minutesOf(hours.breakStartsAt()), minutesOf(hours.breakEndsAt()))) {
                continue;
            }
            LocalTime localTime = LocalTime.of(minute / 60, minute % 60);
            ZonedDateTime start = request.date().atTime(localTime).atZone(zone);
            // A wall-clock time that does not exist (spring-forward gap) shifts forward: skip it.
            if (!start.toLocalTime().equals(localTime)) {
                continue;
            }
            Instant startsAt = start.toInstant();
            Instant endsAt = startsAt.plus(Duration.ofMinutes(request.durationMinutes()));
            if (startsAt.isBefore(earliest) || startsAt.isAfter(latest)) {
                continue;
            }
            if (blocked.stream().anyMatch(b -> startsAt.isBefore(b[1]) && b[0].isBefore(endsAt))) {
                continue;
            }
            slots.add(new Slot(startsAt, endsAt, localTime));
        }
        return slots;
    }

    /** The instants where that local day starts and ends (24 hours, or 23/25 around a daylight-saving change). */
    public static Instant[] dayRange(LocalDate date, ZoneId zone) {
        return new Instant[] {date.atStartOfDay(zone).toInstant(), date.plusDays(1).atStartOfDay(zone).toInstant()};
    }

    /** {@code count} slots spread across the day (first and last included), for the "3-5 options" list. */
    public static List<Slot> pickEvenly(List<Slot> slots, int count) {
        if (count <= 0) {
            return List.of();
        }
        if (slots.size() <= count) {
            return List.copyOf(slots);
        }
        if (count == 1) {
            return List.of(slots.getFirst());
        }
        Set<Integer> indexes = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            indexes.add((int) Math.round((double) i * (slots.size() - 1) / (count - 1)));
        }
        return indexes.stream().map(slots::get).toList();
    }

    /** The {@code count} slots closest in time to {@code target}, in chronological order (RN-24: alternatives). */
    public static List<Slot> pickNearest(List<Slot> slots, Instant target, int count) {
        return slots.stream()
                .sorted(Comparator.comparingLong((Slot s) -> Math.abs(Duration.between(target, s.startsAt()).toMillis())))
                .limit(Math.max(0, count))
                .sorted(Comparator.comparing(Slot::startsAt))
                .toList();
    }

    /**
     * {@code nearCount} slots closest to {@code target}, then the rest of the {@code count} spread evenly over the other
     * free times of the day, in chronological order. Nearest-only bunches up around the target on a 15-minute grid and
     * hides a free evening slot; this keeps the close options and still shows the whole day.
     */
    public static List<Slot> pickNearestAndSpread(List<Slot> slots, Instant target, int count, int nearCount) {
        List<Slot> near = pickNearest(slots, target, Math.min(nearCount, count));
        Set<Instant> chosen = near.stream().map(Slot::startsAt).collect(Collectors.toSet());
        List<Slot> others = slots.stream().filter(s -> !chosen.contains(s.startsAt())).toList();
        return Stream.concat(near.stream(), pickEvenly(others, count - near.size()).stream())
                .sorted(Comparator.comparing(Slot::startsAt))
                .toList();
    }

    private static boolean overlaps(int startA, int endA, int startB, int endB) {
        return startA < endB && startB < endA; // half-open ranges: touching is not overlapping
    }

    private static int minutesOf(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }
}
