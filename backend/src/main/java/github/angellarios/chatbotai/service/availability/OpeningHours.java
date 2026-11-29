package github.angellarios.chatbotai.service.availability;

import java.time.LocalTime;

/** Opening hours of one weekday as wall-clock times in the shop time zone (RN-14). The break may be absent. */
public record OpeningHours(LocalTime opensAt, LocalTime closesAt, LocalTime breakStartsAt, LocalTime breakEndsAt) {

    public boolean hasBreak() {
        return breakStartsAt != null && breakEndsAt != null;
    }
}
