package github.angellarios.chatbotai.dto.response;

import java.time.Instant;
import java.util.List;

/** What the bot would offer on a day, so the admin can check it. {@code time} is local ("HH:mm"). */
public record AvailabilityResponse(String date, String service, String timeZone, List<SlotResponse> slots) {

    public record SlotResponse(Instant startsAt, String time) {
    }
}
