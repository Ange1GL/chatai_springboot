package github.angellarios.chatbotai.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

/** What the ADMIN may change: the shop's own presentation (RN-42). */
public record UpdateShopProfileRequest(
        @Size(min = 1, max = 120) String name,
        @Size(min = 1, max = 1000) String blockedMessage) {

    @JsonIgnore
    @AssertTrue(message = "Provide at least one field")
    public boolean isAtLeastOneField() {
        return name != null || blockedMessage != null;
    }
}
