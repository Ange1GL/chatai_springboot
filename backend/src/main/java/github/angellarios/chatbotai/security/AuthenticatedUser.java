package github.angellarios.chatbotai.security;

import github.angellarios.chatbotai.model.UserRole;

/** The logged-in user as controllers see it ({@code @AuthenticationPrincipal}); loaded from the database on every request. */
public record AuthenticatedUser(Long id, String email, String fullName, UserRole role, boolean mustChangePassword) {
}
