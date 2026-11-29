package github.angellarios.chatbotai.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import github.angellarios.chatbotai.repository.UserRepository;
import github.angellarios.chatbotai.security.AuthCookieFactory;
import github.angellarios.chatbotai.security.CookieAuthenticationFilter;
import github.angellarios.chatbotai.security.SpaCsrfTokenRequestHandler;
import github.angellarios.chatbotai.security.CsrfCookieFilter;
import github.angellarios.chatbotai.security.PasswordChangeGateFilter;
import github.angellarios.chatbotai.security.WebSecurityProperties;
import java.time.Duration;
import java.util.List;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import github.angellarios.chatbotai.security.RateLimitFilter;
import github.angellarios.chatbotai.security.SecurityProblemHandler;
import github.angellarios.chatbotai.security.UserJwtAuthenticationConverter;
import github.angellarios.chatbotai.service.TokenService;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * RN-51: authorization is deny by default. Every route is listed here with who may call it; anything not
 * listed is refused. SecurityConfigTest walks all mapped routes to make sure none is left open by accident.
 */
@Configuration
public class SecurityConfig {

    /** The auth cookies live exactly as long as their tokens. */
    @Bean
    AuthCookieFactory authCookieFactory(WebSecurityProperties web, AuthProperties auth) {
        return new AuthCookieFactory(web, auth.accessTokenTtl(), auth.refreshTokenTtl());
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, UserRepository users, AuthProperties properties, WebSecurityProperties web,
                                            AuthCookieFactory cookies) throws Exception {
        SecurityProblemHandler problems = new SecurityProblemHandler();
        configureCsrf(http, web);
        if (!web.corsAllowedOrigins().isEmpty()) {
            http.cors(cors -> cors.configurationSource(corsSource(web)));
        }
        http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        // open to the world: liveness/readiness, login and refresh
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        // static hello page (src/main/resources/static/hello.html)
                        .requestMatchers(HttpMethod.GET, "/hello", "/hello.html").permitAll()
                        // logout needs only the refresh token (the access token may be the very thing that expired); csrf writes the CSRF cookie
                        .requestMatchers(HttpMethod.POST, "/auth/login", "/auth/refresh", "/auth/logout").permitAll()
                        .requestMatchers(HttpMethod.GET, "/auth/csrf").permitAll()
                        // Meta's webhook: public, protected by its signature (RN-54), not by login
                        .requestMatchers(HttpMethod.GET, "/webhooks/whatsapp").permitAll()
                        .requestMatchers(HttpMethod.POST, "/webhooks/whatsapp").permitAll()
                        // any logged-in user
                        .requestMatchers("/auth/**").authenticated()
                        // SUPERADMIN only (RN-51): user management; later also technical settings and system endpoints
                        .requestMatchers("/admin/users", "/admin/users/**").hasRole("SUPERADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/admin/settings/technical").hasRole("SUPERADMIN")
                        .requestMatchers("/admin/system/**").hasRole("SUPERADMIN")
                        // ADMIN, and SUPERADMIN through the role hierarchy
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(new UserJwtAuthenticationConverter(users)))
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .exceptionHandling(handling -> handling.authenticationEntryPoint(problems).accessDeniedHandler(problems))
                .addFilterBefore(new CookieAuthenticationFilter(cookies), BearerTokenAuthenticationFilter.class)   // after CsrfFilter
                .addFilterBefore(new RateLimitFilter(properties.authRequestsPerMinute()), BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new PasswordChangeGateFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /**
     * CSRF protection by double submit: the XSRF-TOKEN cookie (readable by JavaScript) must come back in the X-XSRF-TOKEN header. A
     * malicious site can make the browser send the cookies, but cannot read the cookie's value to put it in the header.
     *
     * <p>Two modes, chosen by the profile ({@code app.web-security.csrf.enabled}): off for local development with Postman (profile
     * {@code dev}, the default), on everywhere else (profiles {@code csrf} and {@code prod}; also when nothing says otherwise).
     *
     * <p>Not checked: the Meta webhook (it has no cookies and proves itself with its signature), and requests that carry their own
     * {@code Authorization: Bearer} header (Spring's resource server skips CSRF for those by itself). CSRF exists because the browser
     * attaches cookies on its own; a header it cannot attach cross-site is not ambient, so Postman, mobile apps and services have
     * nothing to forge. Requests that depend on a cookie, including login, refresh and logout, are always checked.
     *
     * <p>That last sentence is why the access cookie is turned into a bearer header by {@link CookieAuthenticationFilter} AFTER the CSRF
     * filter, and not by a token resolver: a resolver that reads the cookie would make every cookie request look like a header request and
     * switch CSRF off for exactly the requests that need it (a test, {@code CookieCsrfAuthTest}, guards this).
     */
    private static void configureCsrf(HttpSecurity http, WebSecurityProperties web) throws Exception {
        if (!web.csrf().enabled()) {
            http.csrf(AbstractHttpConfigurer::disable);
            return;
        }
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();      // readable by JavaScript, on purpose
        repository.setCookieCustomizer(cookie -> cookie.secure(web.cookie().secure()).sameSite(web.cookie().sameSite()).path("/"));
        http.csrf(csrf -> csrf
                .csrfTokenRepository(repository)
                .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
                .ignoringRequestMatchers("/webhooks/whatsapp"));
        http.addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class);
    }

    private static CorsConfigurationSource corsSource(WebSecurityProperties web) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(web.corsAllowedOrigins());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Content-Type", "Authorization", "X-XSRF-TOKEN"));
        configuration.setAllowCredentials(true);               // cookies: only with exact origins (checked at startup)
        configuration.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    /** RN-46: SUPERADMIN inherits everything ADMIN can do. */
    @Bean
    RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.fromHierarchy("ROLE_SUPERADMIN > ROLE_ADMIN");
    }

    private static SecretKey secretKey(AuthProperties properties) {
        return new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(AuthProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(secretKey(properties)));
    }

    @Bean
    JwtDecoder jwtDecoder(AuthProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey(properties)).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(TokenService.ISSUER));
        return decoder;
    }
}


