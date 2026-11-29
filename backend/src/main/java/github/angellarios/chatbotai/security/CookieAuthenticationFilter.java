package github.angellarios.chatbotai.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Enumeration;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets the browser's access cookie authenticate a request: if there is no {@code Authorization} header, the cookie's token is
 * presented to the resource server as one.
 *
 * <p><b>Position matters.</b> It runs AFTER the CSRF filter. The resource server skips CSRF for any request that already carries a
 * bearer token (a header cannot be attached by another site, so there is nothing to forge). If this ran earlier, or if the cookie were
 * read by the resource server's own token resolver, every cookie request would look like a bearer request and CSRF would never be
 * checked. Here the CSRF filter sees the request as it really is: no header, only an ambient cookie, so it demands the XSRF header.
 *
 * <p>The cookie is not read on the routes that work without a session (login, refresh, logout, csrf, Meta's webhook): a stale or invalid
 * cookie must not turn "log in again" into a 401.
 */
public class CookieAuthenticationFilter extends OncePerRequestFilter {

    private static final Set<String> NO_COOKIE_PATHS = Set.of("/auth/login", "/auth/refresh", "/auth/logout", "/auth/csrf");

    private final AuthCookieFactory cookies;

    public CookieAuthenticationFilter(AuthCookieFactory cookies) {
        this.cookies = cookies;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (request.getHeader(HttpHeaders.AUTHORIZATION) == null && !NO_COOKIE_PATHS.contains(path) && !path.startsWith("/webhooks/")) {
            String token = cookies.readAccess(request).orElse(null);
            if (token != null) {
                chain.doFilter(new WithBearer(request, "Bearer " + token), response);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    /** The same request with an {@code Authorization} header added. */
    private static final class WithBearer extends HttpServletRequestWrapper {

        private final String value;

        WithBearer(HttpServletRequest request, String value) {
            super(request);
            this.value = value;
        }

        @Override
        public String getHeader(String name) {
            return HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name) ? value : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name) ? Collections.enumeration(Set.of(value)) : super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            Set<String> names = new LinkedHashSet<>(Collections.list(super.getHeaderNames()));
            names.add(HttpHeaders.AUTHORIZATION);
            return Collections.enumeration(names);
        }
    }
}
