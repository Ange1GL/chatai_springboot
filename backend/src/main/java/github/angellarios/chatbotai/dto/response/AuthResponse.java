package github.angellarios.chatbotai.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Login and change-password: the tokens plus the user, so the client knows whether a password change is due. The tokens are null
 * (and left out of the JSON) when they travel in HttpOnly cookies instead of the body.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthResponse(String accessToken, String refreshToken, long expiresIn, UserResponse user) {

    @Override
    public String toString() {
        return "AuthResponse[accessToken=***, refreshToken=***, expiresIn=" + expiresIn + ", user=" + user + "]";
    }

    public static AuthResponse of(TokenResponse tokens, UserResponse user) {
        return new AuthResponse(tokens.accessToken(), tokens.refreshToken(), tokens.expiresIn(), user);
    }

    public AuthResponse withoutTokens() {
        return new AuthResponse(null, null, expiresIn, user);
    }
}
