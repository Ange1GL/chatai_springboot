package github.angellarios.chatbotai.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * The auth cookies. Both are HttpOnly (JavaScript cannot read them) and carry the configured Secure and SameSite attributes. The
 * access cookie lives as long as the access token and goes to every route; the refresh cookie lives as long as the refresh token and
 * is only sent to {@code /auth/*}, so a stolen request to any other route never carries it.
 */
public class AuthCookieFactory {

    private final WebSecurityProperties web;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    /** Built in SecurityConfig with the token lifetimes (the cookie must not outlive its token, nor die before it). */
    public AuthCookieFactory(WebSecurityProperties web, Duration accessTtl, Duration refreshTtl) {
        this.web = web;
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    /** Sets both cookies on the response (login, refresh, change password). */
    public void attach(HttpServletResponse response, String accessToken, String refreshToken) {
        WebSecurityProperties.Cookie c = web.cookie();
        add(response, build(c.accessName(), accessToken, c.accessPath(), accessTtl));
        add(response, build(c.refreshName(), refreshToken, c.refreshPath(), refreshTtl));
    }

    /** Tells the browser to delete both cookies (logout, failed refresh). Same name, path and attributes, with zero life. */
    public void expire(HttpServletResponse response) {
        WebSecurityProperties.Cookie c = web.cookie();
        add(response, build(c.accessName(), "", c.accessPath(), Duration.ZERO));
        add(response, build(c.refreshName(), "", c.refreshPath(), Duration.ZERO));
    }

    public Optional<String> readAccess(HttpServletRequest request) {
        return read(request, web.cookie().accessName());
    }

    public Optional<String> readRefresh(HttpServletRequest request) {
        return read(request, web.cookie().refreshName());
    }

    private ResponseCookie build(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)                          // never configurable: this is the point of the cookie
                .secure(web.cookie().secure())
                .sameSite(web.cookie().sameSite())
                .path(path)
                .maxAge(maxAge)
                .build();
    }

    private static void add(HttpServletResponse response, ResponseCookie cookie) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static Optional<String> read(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (cookie.getName().equals(name) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }
}
