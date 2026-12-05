package github.angellarios.chatbotai.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import github.angellarios.chatbotai.util.PhoneNumbers;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

/**
 * The shop books for someone who came in or called (RN-51). The customer is found by phone, or created with this name. The time
 * must be a real slot of the service: the same availability rules as for the bot apply.
 */
public record CreateAppointmentRequest(
        @NotBlank @Size(max = 40) @Pattern(regexp = "^[+\\d\\s().-]+$", message = "Use digits, spaces, + ( ) - only") String phone,
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,31}$", message = "Use the service code, for example HAIRCUT") String serviceCode,
        @NotNull OffsetDateTime startsAt) {

    @JsonIgnore
    @AssertTrue(message = "Enter the phone with its country code, for example +52 771 271 0797")
    public boolean isPhoneValid() {
        return phone == null || (PhoneNumbers.hasCountryCode(phone) && PhoneNumbers.canonical(phone).isPresent());
    }
}
