package github.angellarios.chatbotai.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.ZoneId;

/** Technical configuration: SUPERADMIN only (RN-51). The limits follow the ranges in the business rules. */
public record UpdateTechnicalSettingsRequest(
        String timeZone,                                  // RN-14
        @Min(5) @Max(60) Integer slotGridMinutes,         // RN-15
        @Min(0) @Max(1440) Integer minLeadMinutes,        // RN-17
        @Min(1) @Max(365) Integer maxWindowDays,          // RN-18
        @Min(0) @Max(10) Integer bufferMinutes,           // RN-19
        @Min(1) @Max(30) Integer holdMinutes,             // RN-22
        @Min(1) @Max(10) Integer maxActiveAppointments,   // RN-26
        @Min(0) @Max(72) Integer cancellationMinHours) {  // RN-35

    @JsonIgnore
    @AssertTrue(message = "Unknown IANA time zone")
    public boolean isTimeZoneKnown() {
        return timeZone == null || ZoneId.getAvailableZoneIds().contains(timeZone);
    }

    @JsonIgnore
    @AssertTrue(message = "Provide at least one field")
    public boolean isAtLeastOneField() {
        return timeZone != null || slotGridMinutes != null || minLeadMinutes != null || maxWindowDays != null
                || bufferMinutes != null || holdMinutes != null || maxActiveAppointments != null || cancellationMinHours != null;
    }
}
