package github.angellarios.chatbotai.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The code is the stable identifier and cannot change. Services are disabled, never deleted (RN-05). */
public record UpdateServiceRequest(
        @Size(min = 1, max = 80) String name,
        @Min(0) @Max(10_000_000) Integer priceCents,
        @Pattern(regexp = "^[A-Z]{3}$", message = "Use a 3-letter uppercase currency code") String currency,
        @Min(5) @Max(480) Integer durationMinutes,
        Boolean active) {

    @JsonIgnore
    @AssertTrue(message = "Provide at least one field")
    public boolean isAtLeastOneField() {
        return name != null || priceCents != null || currency != null || durationMinutes != null || active != null;
    }
}
