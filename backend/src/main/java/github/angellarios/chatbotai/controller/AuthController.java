package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.request.ChangePasswordRequest;
import github.angellarios.chatbotai.dto.request.LoginRequest;
import github.angellarios.chatbotai.dto.request.RefreshTokenRequest;
import github.angellarios.chatbotai.dto.response.AuthResponse;
import github.angellarios.chatbotai.dto.response.TokenResponse;
import github.angellarios.chatbotai.dto.response.UserResponse;
import github.angellarios.chatbotai.exception.InvalidCredentialsException;
import github.angellarios.chatbotai.security.AuthCookieFactory;
import github.angellarios.chatbotai.security.AuthenticatedUser;
import github.angellarios.chatbotai.security.WebSecurityProperties;
import github.angellarios.chatbotai.service.AuthService;
import github.angellarios.chatbotai.util.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * RN-48..50, RN-55. Who may call what is decided in SecurityConfig.
 *
 * <p>A browser keeps its session in two HttpOnly cookies (access and refresh), set here on login, refresh and change-password and
 * deleted on logout. The JSON body carries the tokens only when {@code app.web-security.tokens-in-body} is on (development, Postman,
 * mobile apps): by default a token never appears in a body, where JavaScript could read it. Because a cookie is sent by the browser on its
 * own, requests that rely on one need the CSRF header (see SecurityConfig and {@code GET /auth/csrf}).
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService auth;
    private final AuthCookieFactory cookies;
    private final WebSecurityProperties web;

    public AuthController(AuthService auth, AuthCookieFactory cookies, WebSecurityProperties web) {
        this.auth = auth;
        this.cookies = cookies;
        this.web = web;
    }

    /**
     * Writes the {@code XSRF-TOKEN} cookie (readable by JavaScript, unlike the auth cookies). A single-page app calls this once
     * before its first POST, then copies the cookie's value into the {@code X-XSRF-TOKEN} header of every unsafe request. The cookie
     * itself is written by {@code CsrfCookieFilter}: this endpoint only has to exist and answer.
     */
    @GetMapping("/csrf")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void csrf() {
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http, HttpServletResponse response) {
        AuthResponse result = auth.login(request, RequestContext.from(http));
        cookies.attach(response, result.accessToken(), result.refreshToken());
        return web.tokensInBody() ? result : result.withoutTokens();
    }

    /**
     * The refresh token comes from its cookie. The body is read only when tokens-in-body is on (clients that are not browsers). A
     * refresh that fails also deletes the cookies, so the browser stops sending a dead token.
     */
    @PostMapping("/refresh")
    public TokenResponse refresh(@RequestBody(required = false) RefreshTokenRequest body, HttpServletRequest http, HttpServletResponse response) {
        String token = refreshTokenOf(body, http);
        try {
            if (token == null) {
                throw new InvalidCredentialsException();
            }
            TokenResponse result = auth.refresh(token, RequestContext.from(http));
            cookies.attach(response, result.accessToken(), result.refreshToken());
            return web.tokensInBody() ? result : result.withoutTokens();
        } catch (InvalidCredentialsException e) {
            cookies.expire(response);
            throw e;
        }
    }

    /**
     * Works with the refresh token alone (cookie, or body when allowed), without a valid access token: an expired access token is the
     * usual reason to log out. It always answers 204 and always deletes the cookies; the login is revoked when the token is known.
     */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@AuthenticationPrincipal AuthenticatedUser caller, @RequestBody(required = false) RefreshTokenRequest body,
                       HttpServletRequest http, HttpServletResponse response) {
        String token = refreshTokenOf(body, http);
        if (token != null) {
            if (caller != null) {
                auth.logout(caller.id(), token, RequestContext.from(http));     // a Bearer caller can only end their own login
            } else {
                auth.logout(token, RequestContext.from(http));                 // anonymous: the refresh token is the proof
            }
        }
        cookies.expire(response);
    }

    @PostMapping("/change-password")
    public AuthResponse changePassword(@AuthenticationPrincipal AuthenticatedUser user,
                                       @Valid @RequestBody ChangePasswordRequest request, HttpServletRequest http, HttpServletResponse response) {
        AuthResponse result = auth.changePassword(user.id(), request, RequestContext.from(http));
        cookies.attach(response, result.accessToken(), result.refreshToken());
        return web.tokensInBody() ? result : result.withoutTokens();
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        return auth.me(user.id());
    }

    private String refreshTokenOf(RefreshTokenRequest body, HttpServletRequest http) {
        return cookies.readRefresh(http)
                .orElseGet(() -> web.tokensInBody() && body != null && body.refreshToken() != null && !body.refreshToken().isBlank() ? body.refreshToken() : null);
    }
}
