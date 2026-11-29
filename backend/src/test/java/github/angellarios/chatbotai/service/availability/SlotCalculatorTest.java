package github.angellarios.chatbotai.service.availability;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** RN-14..RN-20: the pure calculation, no Spring and no database. */
class SlotCalculatorTest {

    // Mexico City has no daylight saving time since 2022: local = UTC-6 all year.
    static final ZoneId MX = ZoneId.of("America/Mexico_City");
    static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z"); // Friday 06:00 local
    static final LocalDate DAY = LocalDate.parse("2026-12-01");      // a Tuesday, 4 days ahead

    static final OpeningHours OPEN_10_TO_20 = new OpeningHours(LocalTime.of(10, 0), LocalTime.of(20, 0), null, null);

    /** UTC instant of a local Mexico City wall-clock time. */
    static Instant mx(LocalDate date, String time) {
        return OffsetDateTime.parse(date + "T" + time + ":00-06:00").toInstant();
    }

    static BusyInterval appointment(String from, String to) {
        return new BusyInterval(BusyInterval.Kind.APPOINTMENT, mx(DAY, from), mx(DAY, to));
    }

    static BusyInterval block(String from, String to) {
        return new BusyInterval(BusyInterval.Kind.BLOCK, mx(DAY, from), mx(DAY, to));
    }

    static SlotRequest request() {
        return new SlotRequest(DAY, MX, OPEN_10_TO_20, 30, 15, 0, 60, 30, NOW, List.of());
    }

    /** Builds a request starting from the defaults and changing what the test cares about. */
    static List<String> times(UnaryOperator<SlotRequestBuilder> change) {
        SlotRequestBuilder builder = change.apply(new SlotRequestBuilder(request()));
        return SlotCalculator.compute(builder.build()).stream().map(s -> s.time().toString()).toList();
    }

    static List<String> times() {
        return times(b -> b);
    }

    /** Small helper so each test reads like "the default day, but with a 45-minute service". */
    static final class SlotRequestBuilder {
        LocalDate date;
        ZoneId zone;
        OpeningHours hours;
        int duration;
        int grid;
        int buffer;
        int lead;
        int window;
        Instant now;
        List<BusyInterval> busy;

        SlotRequestBuilder(SlotRequest base) {
            date = base.date(); zone = base.zone(); hours = base.hours(); duration = base.durationMinutes(); grid = base.gridMinutes();
            buffer = base.bufferMinutes(); lead = base.minLeadMinutes(); window = base.maxWindowDays(); now = base.now(); busy = base.busy();
        }

        SlotRequestBuilder date(String d) { date = LocalDate.parse(d); return this; }
        SlotRequestBuilder zone(String z) { zone = ZoneId.of(z); return this; }
        SlotRequestBuilder hours(OpeningHours h) { hours = h; return this; }
        SlotRequestBuilder duration(int m) { duration = m; return this; }
        SlotRequestBuilder grid(int m) { grid = m; return this; }
        SlotRequestBuilder buffer(int m) { buffer = m; return this; }
        SlotRequestBuilder lead(int m) { lead = m; return this; }
        SlotRequestBuilder window(int d) { window = d; return this; }
        SlotRequestBuilder now(Instant i) { now = i; return this; }
        SlotRequestBuilder busy(BusyInterval... b) { busy = List.of(b); return this; }

        SlotRequest build() {
            return new SlotRequest(date, zone, hours, duration, grid, buffer, lead, window, now, busy);
        }
    }

    @Test
    void rn15_offersEvery15MinutesFromOpeningUntilTheServiceStillFits() {
        List<String> all = times();
        assertThat(all).hasSize(39);
        assertThat(all.get(0)).isEqualTo("10:00");
        assertThat(all.get(1)).isEqualTo("10:15");
        assertThat(all.getLast()).isEqualTo("19:30"); // 19:30 + 30 min = 20:00
    }

    @Test
    void rn16_aLongerServiceStopsEarlierBecauseTheWholeDurationMustFit() {
        List<String> combo = times(b -> b.duration(45));
        assertThat(combo.getLast()).isEqualTo("19:15");
        assertThat(combo).doesNotContain("19:30");
    }

    @Test
    void rn15_honorsAnotherGrid() {
        assertThat(times(b -> b.grid(30)).subList(0, 3)).containsExactly("10:00", "10:30", "11:00");
    }

    @Test
    void rn14_returnsUtcInstantsForTheLocalTimes() {
        Slot first = SlotCalculator.compute(request()).getFirst();
        assertThat(first.startsAt()).isEqualTo(Instant.parse("2026-12-01T16:00:00Z"));
        assertThat(first.endsAt()).isEqualTo(Instant.parse("2026-12-01T16:30:00Z"));
    }

    @Test
    void rn14_aClosedDayHasNoSlots() {
        assertThat(times(b -> b.hours(null))).isEmpty();
    }

    @Test
    void aZeroDurationOrGridOffersNothingInsteadOfLoopingForever() {
        assertThat(times(b -> b.duration(0))).isEmpty();
        assertThat(times(b -> b.grid(0))).isEmpty();
    }

    @Nested
    class Breaks {
        final OpeningHours withLunch = new OpeningHours(LocalTime.of(10, 0), LocalTime.of(20, 0), LocalTime.of(14, 0), LocalTime.of(15, 0));

        @Test
        void rn14_neverOverlapsTheBreakButMayEndExactlyWhenItStartsOrStartWhenItEnds() {
            List<String> result = times(b -> b.hours(withLunch));
            assertThat(result).contains("13:30");            // ends 14:00
            assertThat(result).doesNotContain("13:45", "14:00", "14:45");
            assertThat(result).contains("15:00");
            assertThat(result).hasSize(34);
        }
    }

    @Nested
    class BusyTime {
        @Test
        void removesSlotsThatOverlapAnAppointmentButKeepsTheOnesThatTouchIt() {
            List<String> result = times(b -> b.busy(appointment("11:00", "11:30")));
            assertThat(result).contains("10:30");            // ends exactly at 11:00
            assertThat(result).doesNotContain("10:45", "11:00", "11:15");
            assertThat(result).contains("11:30");            // starts exactly at 11:30
        }

        @Test
        void rn16_aGapShorterThanTheServiceIsNotOffered() {
            BusyInterval[] busy = {appointment("11:00", "11:30"), appointment("11:50", "12:30")}; // 20-minute gap
            assertThat(times(b -> b.busy(busy))).doesNotContain("11:30");
            assertThat(times(b -> b.busy(busy).duration(20))).contains("11:30");
        }

        @Test
        void rn20_manualBlocksRemoveSlotsToo() {
            List<String> result = times(b -> b.busy(block("12:00", "13:00")));
            assertThat(result).doesNotContain("12:00", "12:45");
            assertThat(result).contains("11:30", "13:00");
        }
    }

    @Nested
    class LeadTimeAndWindow {
        final Instant tenTwenty = mx(DAY, "10:20"); // "now" is 10:20 on the day itself

        @Test
        void rn17_skipsSlotsThatStartBeforeNowPlusLeadTime() {
            assertThat(times(b -> b.now(tenTwenty).lead(60)).getFirst()).isEqualTo("11:30"); // earliest 11:20 -> next grid point
        }

        @Test
        void rn17_neverOffersASlotInThePast() {
            assertThat(times(b -> b.now(tenTwenty).lead(0)).getFirst()).isEqualTo("10:30");
        }

        @Test
        void rn17_nothingIsLeftWhenTheDayIsOver() {
            assertThat(times(b -> b.now(mx(DAY, "19:50")).lead(0))).isEmpty();
        }

        @Test
        void rn18_offersDaysUpToTheWindowAndNothingBeyondIt() {
            assertThat(times(b -> b.date("2026-12-26"))).hasSize(39); // 29 days ahead
            assertThat(times(b -> b.date("2026-12-27"))).isEmpty();   // starts after now + 30 days
            assertThat(times(b -> b.date("2027-01-15"))).isEmpty();
        }

        @Test
        void rn18_honorsAShorterWindow() {
            assertThat(times(b -> b.window(3))).isEmpty(); // the 1st is 4 days away
        }
    }

    @Nested
    class Buffer {
        @Test
        void rn19_keepsTheBufferFreeAroundAppointments() {
            List<String> result = times(b -> b.busy(appointment("11:00", "11:30")).buffer(10));
            assertThat(result).contains("10:15");            // ends 10:45, buffer starts 10:50
            assertThat(result).doesNotContain("10:30");      // ends 11:00, inside the buffer
            assertThat(result).doesNotContain("11:30");      // starts inside the buffer after
            assertThat(result).contains("11:45");
        }

        @Test
        void rn19_doesNotPadManualBlocks() {
            List<String> result = times(b -> b.busy(block("11:00", "11:30")).buffer(10));
            assertThat(result).contains("10:30", "11:30");
        }
    }

    @Nested
    class DaylightSaving {
        final OpeningHours early = new OpeningHours(LocalTime.of(1, 0), LocalTime.of(4, 0), null, null);

        @Test
        void skipsWallClockTimesThatDoNotExistWhenClocksJumpForward() {
            // 2027-03-14: 02:00 EST becomes 03:00 EDT
            List<Slot> slots = SlotCalculator.compute(new SlotRequestBuilder(request())
                    .date("2027-03-14").zone("America/New_York").hours(early).grid(30).now(Instant.parse("2027-03-10T00:00:00Z")).lead(0).build());
            assertThat(slots).extracting(s -> s.time().toString()).containsExactly("01:00", "01:30", "03:00", "03:30");
            assertThat(slots.get(0).startsAt()).isEqualTo(Instant.parse("2027-03-14T06:00:00Z")); // 01:00 EST
            assertThat(slots.get(2).startsAt()).isEqualTo(Instant.parse("2027-03-14T07:00:00Z")); // 03:00 EDT
        }

        @Test
        void neverOffersTheSameTimeTwiceWhenClocksGoBack() {
            List<Slot> slots = SlotCalculator.compute(new SlotRequestBuilder(request())
                    .date("2027-11-07").zone("America/New_York").hours(early).grid(30).now(Instant.parse("2027-11-03T00:00:00Z")).lead(0).build());
            List<String> listed = slots.stream().map(s -> s.time().toString()).toList();
            assertThat(listed).doesNotHaveDuplicates();
            assertThat(slots).extracting(Slot::startsAt).doesNotHaveDuplicates();
        }
    }

    @Test
    void dayRangeCoversTheLocalDayAnd23HoursOnASpringForwardDay() {
        Instant[] normal = SlotCalculator.dayRange(LocalDate.parse("2026-12-01"), MX);
        assertThat(normal[0]).isEqualTo(Instant.parse("2026-12-01T06:00:00Z"));
        assertThat(normal[1]).isEqualTo(Instant.parse("2026-12-02T06:00:00Z"));

        Instant[] shortDay = SlotCalculator.dayRange(LocalDate.parse("2027-03-14"), ZoneId.of("America/New_York"));
        assertThat(java.time.Duration.between(shortDay[0], shortDay[1]).toHours()).isEqualTo(23);
    }

    @Nested
    class PickingSlotsToOffer {
        final List<Slot> all = SlotCalculator.compute(request());

        @Test
        void pickEvenlySpreadsOptionsAcrossTheDayFirstAndLastIncluded() {
            List<Slot> picked = SlotCalculator.pickEvenly(all, 5);
            assertThat(picked).hasSize(5);
            assertThat(picked.getFirst().time()).isEqualTo(LocalTime.of(10, 0));
            assertThat(picked.getLast().time()).isEqualTo(LocalTime.of(19, 30));
            assertThat(picked).extracting(Slot::startsAt).isSorted();
        }

        @Test
        void pickEvenlyReturnsEverythingWhenThereAreFewSlots() {
            assertThat(SlotCalculator.pickEvenly(all.subList(0, 3), 5)).hasSize(3);
            assertThat(SlotCalculator.pickEvenly(all, 1)).hasSize(1);
            assertThat(SlotCalculator.pickEvenly(all, 0)).isEmpty();
        }

        @Test
        void nearestAndSpreadKeepsTheClosestTimesAndStillReachesTheEndOfTheDay() {
            List<Slot> picked = SlotCalculator.pickNearestAndSpread(all, mx(DAY, "16:00"), 9, 4);
            assertThat(picked).hasSize(9).doesNotHaveDuplicates();
            assertThat(picked).extracting(Slot::startsAt).isSorted();
            assertThat(picked).extracting(s -> s.time().toString()).contains("15:45", "16:00", "16:15");
            assertThat(picked.getFirst().time()).isEqualTo(LocalTime.of(10, 0));      // the morning is not hidden
            assertThat(picked.getLast().time()).isEqualTo(LocalTime.of(19, 30));      // nor the end of the day
        }

        @Test
        void nearestAndSpreadReturnsEverythingWhenThereAreFewSlots() {
            assertThat(SlotCalculator.pickNearestAndSpread(all.subList(0, 3), mx(DAY, "10:00"), 9, 4)).hasSize(3);
        }

        @Test
        void rn24_pickNearestOffersTheClosestAlternativesInTimeOrder() {
            List<Slot> picked = SlotCalculator.pickNearest(all, mx(DAY, "11:00"), 3);
            assertThat(picked).extracting(s -> s.time().toString()).containsExactly("10:45", "11:00", "11:15");
        }
    }
}
