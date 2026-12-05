package github.angellarios.chatbotai.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import github.angellarios.chatbotai.util.PhoneNumbers;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** RN-38, RN-39: the admin types the number with its country code ("+52 ..."), in any common format; it is stored in canonical form. */
public record BlockCustomerRequest(
        @NotBlank @Size(max = 40) @Pattern(regexp = "^[+\\d\\s().-]+$", message = "Use digits, spaces, + ( ) - only") String phone,
        @Size(min = 1, max = 120) String name,
        /** Internal: never shown to the customer (RN-39). */
        @NotBlank @Size(max = 500) String reason) {

    @JsonIgnore
    @AssertTrue(message = "Enter the phone with its country code, for example +52 771 271 0797")
    public boolean isPhoneValid() {
        return phone == null || (PhoneNumbers.hasCountryCode(phone) && PhoneNumbers.canonical(phone).isPresent());
    }
}
