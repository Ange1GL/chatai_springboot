package github.angellarios.chatbotai.dto.response;

/** Hours of one weekday (0 = Sunday .. 6 = Saturday), as "HH:MM". */
public record DayHoursResponse(int weekday, String opensAt, String closesAt, String breakStartsAt, String breakEndsAt) {
}
