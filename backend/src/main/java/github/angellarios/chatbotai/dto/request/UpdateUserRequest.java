package github.angellarios.chatbotai.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import github.angellarios.chatbotai.model.UserRole;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

/** A partial update: only the fields that are present change. */
public record UpdateUserRequest(
        @Size(min = 1, max = 120) String fullName,
        UserRole role,
        Boolean active) {

    @JsonIgnore
    @AssertTrue(message = "Provide at least one field")
    public boolean isAtLeastOneField() {
        return fullName != null || role != null || active != null;
    }
}
