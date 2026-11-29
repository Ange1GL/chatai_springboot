package github.angellarios.chatbotai.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(@NotBlank @Size(min = 12, max = 128) String temporaryPassword) {

    @Override
    public String toString() {
        return "ResetPasswordRequest[temporaryPassword=***]";
    }
}
