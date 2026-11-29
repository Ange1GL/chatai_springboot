package github.angellarios.chatbotai.model;

/**
 * RN-46: two profiles only. SUPERADMIN inherits every ADMIN permission (see the role hierarchy in
 * SecurityConfig); ADMIN has none of the superadmin-only ones.
 */
public enum UserRole {
    ADMIN,
    SUPERADMIN
}
