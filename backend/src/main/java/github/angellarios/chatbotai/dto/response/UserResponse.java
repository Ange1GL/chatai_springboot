package github.angellarios.chatbotai.dto.response;

import github.angellarios.chatbotai.model.UserRole;
import java.time.Instant;

/** A user as the API shows it: never the password hash. */
public record UserResponse(
        Long id,
        String email,
        String fullName,
        UserRole role,
        boolean active,
        boolean mustChangePassword,
        Instant lastLoginAt,
        Instant createdAt) {
}
