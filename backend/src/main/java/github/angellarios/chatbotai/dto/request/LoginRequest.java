package github.angellarios.chatbotai.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** RN-48: email + password. The length limits only bound the hashing cost; the real policy applies when a password is set. */
public record LoginRequest(
        @NotBlank @Size(max = 254) String email,
        @NotBlank @Size(max = 128) String password) {

    /** Spring logs request bodies with toString() at DEBUG: never let the password into it. */
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", password=***]";
    }
}
