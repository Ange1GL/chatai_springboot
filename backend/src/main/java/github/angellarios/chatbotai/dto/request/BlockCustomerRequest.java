package github.angellarios.chatbotai.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import github.angellarios.chatbotai.util.PhoneNumbers;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** RN-38, RN-39: the admin may type the number in any common format; it is stored in canonical form. */
public record BlockCustomerRequest(
        @NotBlank @Size(max = 40) @Pattern(regexp = "^[+\\d\\s().-]+$", message = "Use digits, spaces, + ( ) - only") String phone,
        @Size(min = 1, max = 120) String name,
        /** Internal: never shown to the customer (RN-39). */
        @NotBlank @Size(max = 500) String reason) {

    @JsonIgnore
    @AssertTrue(message = "Enter a valid phone number (8 to 15 digits)")
    public boolean isPhoneValid() {
        return phone == null || PhoneNumbers.canonical(phone).isPresent();
    }
}
