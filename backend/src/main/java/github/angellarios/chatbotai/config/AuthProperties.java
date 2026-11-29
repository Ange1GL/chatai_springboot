package github.angellarios.chatbotai.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * RN-48..50. Bound from {@code app.auth.*}; the app fails at startup if the secret is missing or too short.
 *
 * @param jwtSecret      HS256 key, at least 32 characters (use {@code openssl rand -base64 48}). No default.
 * @param accessTokenTtl RN-49: 15 minutes
 * @param refreshTokenTtl RN-49: 7 days
 * @param loginMaxAttempts RN-50: failed attempts before the account locks
 * @param loginLock       RN-50: how long it stays locked
 * @param authRequestsPerMinute per-IP limit on /auth/*; 0 switches it off (tests)
 */
@Validated
@ConfigurationProperties("app.auth")
public record AuthProperties(
        @NotBlank @Size(min = 32, message = "must be at least 32 characters") String jwtSecret,
        @NotNull @DefaultValue("15m") Duration accessTokenTtl,
        @NotNull @DefaultValue("7d") Duration refreshTokenTtl,
        @Min(1) @DefaultValue("5") int loginMaxAttempts,
        @NotNull @DefaultValue("15m") Duration loginLock,
        @Min(0) @DefaultValue("20") int authRequestsPerMinute) {
}
