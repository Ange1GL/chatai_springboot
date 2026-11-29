package github.angellarios.chatbotai.service.availability;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Everything the calculation needs, as plain values (RN-14..RN-20).
 *
 * @param date            calendar day in the shop time zone
 * @param hours           hours for that weekday, or null when the shop is closed that day
 * @param durationMinutes service duration (internal, RN-01)
 * @param gridMinutes     RN-15
 * @param bufferMinutes   RN-19, 0-10
 * @param minLeadMinutes  RN-17
 * @param maxWindowDays   RN-18
 * @param busy            unexpired HELD and CONFIRMED appointments plus manual blocks (RN-16, RN-21)
 */
public record SlotRequest(
        LocalDate date,
        ZoneId zone,
        OpeningHours hours,
        int durationMinutes,
        int gridMinutes,
        int bufferMinutes,
        int minLeadMinutes,
        int maxWindowDays,
        Instant now,
        List<BusyInterval> busy) {

    public SlotRequest withBusy(List<BusyInterval> newBusy) {
        return new SlotRequest(date, zone, hours, durationMinutes, gridMinutes, bufferMinutes, minLeadMinutes, maxWindowDays, now, newBusy);
    }
}
