package github.angellarios.chatbotai.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code app.web-security.*}: how a browser client keeps its session. The access token (15 min) and the refresh token (7 days) travel
 * in HttpOnly cookies, so JavaScript can never read them (XSS cannot steal them), and CSRF protection (double submit of the
 * {@code XSRF-TOKEN} cookie in the {@code X-XSRF-TOKEN} header) stops another site from using those cookies.
 *
 * <p>Two profiles choose the mode: {@code dev} (default) turns CSRF off and also returns the tokens in the JSON body, so Postman and
 * curl work without ceremony; {@code csrf} (and {@code prod}) turn it on. The defaults here are the SAFE ones: a profile that sets
 * nothing gets CSRF on, Secure cookies and no tokens in the body.
 *
 * @param csrf          CSRF protection for requests that rely on cookies
 * @param tokensInBody  also return the tokens in the JSON body of login, refresh and change-password. Only for development and
 *                      non-browser clients: a token in a response body is a token JavaScript can read
 * @param cookie        attributes of the auth cookies
 * @param corsAllowedOrigins origins (exact, no wildcard) that may call the API from a browser with cookies; empty = no CORS
 */
@Validated
@ConfigurationProperties("app.web-security")
public record WebSecurityProperties(
        @Valid @DefaultValue Csrf csrf,
        @DefaultValue("false") boolean tokensInBody,
        @Valid @DefaultValue Cookie cookie,
        @DefaultValue List<String> corsAllowedOrigins) {

    public WebSecurityProperties {
        if ("None".equals(cookie.sameSite()) && !cookie.secure()) {
            throw new IllegalArgumentException("app.web-security.cookie.same-site=None needs secure=true (browsers reject it otherwise)");
        }
        if (corsAllowedOrigins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalArgumentException("app.web-security.cors-allowed-origins must list exact origins: cookies and '*' do not mix");
        }
    }

    public record Csrf(@DefaultValue("true") boolean enabled) {
    }

    /**
     * @param secure      only sent over HTTPS. True everywhere except local HTTP development
     * @param sameSite    Lax (default), Strict, or None (cross-site SPA on another domain: needs secure and CSRF)
     * @param accessPath  where the access cookie is sent: every route
     * @param refreshPath where the refresh cookie is sent: only /auth/* (refresh, logout, change-password), never the rest of the API
     */
    public record Cookie(
            @DefaultValue("true") boolean secure,
            @NotBlank @Pattern(regexp = "Lax|Strict|None") @DefaultValue("Lax") String sameSite,
            @NotBlank @DefaultValue("access_token") String accessName,
            @NotBlank @DefaultValue("refresh_token") String refreshName,
            @NotBlank @DefaultValue("/") String accessPath,
            @NotBlank @DefaultValue("/auth") String refreshPath) {
    }
}
