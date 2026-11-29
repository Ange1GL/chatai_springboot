package github.angellarios.chatbotai.model;

/** RN-52: security-relevant events that are audited. */
public enum AuthEvent {
    LOGIN_SUCCESS,
    LOGIN_FAILED,
    LOGIN_LOCKED,
    LOGOUT,
    TOKEN_REFRESHED,
    TOKEN_REUSE_DETECTED,
    PASSWORD_CHANGED,
    USER_CREATED,
    USER_UPDATED,
    USER_DISABLED,
    USER_ENABLED,
    ROLE_CHANGED
}
