package github.angellarios.chatbotai.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** RN-03: price in whole currency units (200 means 200 pesos) and an explicit currency, never a decimal. */
public record CreateServiceRequest(
        @NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,31}$", message = "Use uppercase letters, digits and _") String code,
        @NotBlank @Size(max = 80) String name,
        @NotNull @Min(0) @Max(100_000) Integer price,
        @Pattern(regexp = "^[A-Z]{3}$", message = "Use a 3-letter uppercase currency code") String currency,
        @NotNull @Min(5) @Max(480) Integer durationMinutes) {
}
