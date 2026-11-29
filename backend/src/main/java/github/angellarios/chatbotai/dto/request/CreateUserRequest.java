package github.angellarios.chatbotai.dto.request;

import github.angellarios.chatbotai.model.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** RN-47: only a SUPERADMIN creates users, with a temporary password the user must change. */
public record CreateUserRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 120) String fullName,
        @NotNull UserRole role,
        @NotBlank @Size(min = 12, max = 128) String temporaryPassword) {

    @Override
    public String toString() {
        return "CreateUserRequest[email=" + email + ", fullName=" + fullName + ", role=" + role + ", temporaryPassword=***]";
    }
}
