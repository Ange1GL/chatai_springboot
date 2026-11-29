package github.angellarios.chatbotai.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** RN-14: wall-clock time in the shop time zone, "HH:MM" (24 hours). Fixed width, so the text compares in time order. */
public record UpsertHoursRequest(
        @NotNull @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Use HH:MM (24 hours)") String opensAt,
        @NotNull @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Use HH:MM (24 hours)") String closesAt,
        @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Use HH:MM (24 hours)") String breakStartsAt,
        @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Use HH:MM (24 hours)") String breakEndsAt) {

    @JsonIgnore
    @AssertTrue(message = "closesAt must be after opensAt")
    public boolean isClosingAfterOpening() {
        return opensAt == null || closesAt == null || closesAt.compareTo(opensAt) > 0;
    }

    @JsonIgnore
    @AssertTrue(message = "Provide both break times or neither")
    public boolean isBreakComplete() {
        return (breakStartsAt == null) == (breakEndsAt == null);
    }

    @JsonIgnore
    @AssertTrue(message = "The break must be after it starts and inside the opening hours")
    public boolean isBreakInsideHours() {
        if (breakStartsAt == null || breakEndsAt == null || opensAt == null || closesAt == null) {
            return true;
        }
        return breakEndsAt.compareTo(breakStartsAt) > 0 && breakStartsAt.compareTo(opensAt) >= 0 && breakEndsAt.compareTo(closesAt) <= 0;
    }
}
