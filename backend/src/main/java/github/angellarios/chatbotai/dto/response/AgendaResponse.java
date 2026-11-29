package github.angellarios.chatbotai.dto.response;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** The agenda of one day, a week, or up to 31 days, in the shop time zone. */
public record AgendaResponse(String timeZone, List<Day> days) {

    /**
     * @param hours  the opening hours of that weekday, null when the shop is closed
     * @param counts appointments listed that day, per status
     */
    public record Day(LocalDate date, DayHoursResponse hours, List<AppointmentResponse> appointments, List<TimeBlockResponse> blocks, Map<String, Integer> counts) {
    }
}
