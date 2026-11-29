package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.AuthProperties;
import github.angellarios.chatbotai.dto.response.TokenResponse;
import github.angellarios.chatbotai.model.RefreshTokenEntity;
import github.angellarios.chatbotai.repository.RefreshTokenRepository;
import github.angellarios.chatbotai.util.RequestContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-49: a short-lived access JWT plus an opaque rotating refresh token (only its hash is stored). */
@Service
public class TokenService {

    public static final String ISSUER = "chatbotai";

    /** What happened to a refresh token that was presented. */
    public sealed interface RotateResult {
        /** Spent and replaced: the new refresh token. */
        record Rotated(Long userId, String refreshToken) implements RotateResult {
        }

        /** The token was already spent: the whole family has been revoked (probable theft). */
        record Reuse(Long userId) implements RotateResult {
        }

        record Invalid() implements RotateResult {
        }
    }

    private final JwtEncoder jwtEncoder;
    private final RefreshTokenRepository refreshTokens;
    private final AuthProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public TokenService(JwtEncoder jwtEncoder, RefreshTokenRepository refreshTokens, AuthProperties properties, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.refreshTokens = refreshTokens;
        this.properties = properties;
        this.clock = clock;
    }

    /** Starts a new login: a new token family with its first refresh token. */
    @Transactional
    public TokenResponse issue(Long userId, RequestContext context) {
        String refreshToken = newOpaqueToken();
        save(userId, UUID.randomUUID(), refreshToken, context);
        return pair(userId, refreshToken);
    }

    /** Builds the response for a refresh token that already exists (just issued or just rotated). */
    public TokenResponse pair(Long userId, String refreshToken) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(String.valueOf(userId))
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTokenTtl()))
                .build();
        String accessToken = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new TokenResponse(accessToken, refreshToken, properties.accessTokenTtl().toSeconds());
    }

    /**
     * Spends a refresh token and issues its successor in the same family. Using a token that was already
     * spent revokes the whole family (theft detection).
     */
    @Transactional
    public RotateResult rotate(String rawToken, RequestContext context) {
        Instant now = clock.instant();
        Optional<RefreshTokenEntity> found = refreshTokens.findByTokenHash(sha256(rawToken));
        if (found.isEmpty()) {
            return new RotateResult.Invalid();
        }
        RefreshTokenEntity current = found.get();
        if (current.getRevokedAt() != null) {
            refreshTokens.revokeFamily(current.getFamilyId(), now);
            return new RotateResult.Reuse(current.getUserId());
        }
        if (!current.getExpiresAt().isAfter(now)) {
            return new RotateResult.Invalid();
        }
        if (refreshTokens.claim(current.getId(), now) == 0) {
            // another request spent the same token a moment ago: same as reuse
            refreshTokens.revokeFamily(current.getFamilyId(), now);
            return new RotateResult.Reuse(current.getUserId());
        }
        String next = newOpaqueToken();
        RefreshTokenEntity successor = save(current.getUserId(), current.getFamilyId(), next, context);
        refreshTokens.setReplacedBy(current.getId(), successor.getId());
        return new RotateResult.Rotated(current.getUserId(), next);
    }

    /** Revokes the whole login (family) of this token. Unknown or foreign tokens are ignored. */
    @Transactional
    public void revokeFamilyOf(String rawToken, Long userId) {
        refreshTokens.findByTokenHash(sha256(rawToken))
                .filter(row -> row.getUserId().equals(userId))
                .ifPresent(row -> refreshTokens.revokeFamily(row.getFamilyId(), clock.instant()));
    }

    /**
     * Logout from the refresh token alone (the access token may already have expired, which is when the cookie flow needs to log
     * out most): revokes the whole login and says whose it was. Unknown tokens do nothing.
     */
    @Transactional
    public Optional<Long> revokeFamilyOf(String rawToken) {
        Optional<RefreshTokenEntity> row = refreshTokens.findByTokenHash(sha256(rawToken));
        row.ifPresent(r -> refreshTokens.revokeFamily(r.getFamilyId(), clock.instant()));
        return row.map(RefreshTokenEntity::getUserId);
    }

    /** RN-53: every session of the user ends (disable, profile change, password change). */
    @Transactional
    public void revokeAllForUser(Long userId) {
        refreshTokens.revokeAllForUser(userId, clock.instant());
    }

    private RefreshTokenEntity save(Long userId, UUID familyId, String rawToken, RequestContext context) {
        RefreshTokenEntity row = new RefreshTokenEntity();
        row.setUserId(userId);
        row.setTokenHash(sha256(rawToken));
        row.setFamilyId(familyId);
        row.setExpiresAt(clock.instant().plus(properties.refreshTokenTtl()));
        row.setIp(context.ip());
        row.setUserAgent(context.userAgent());
        return refreshTokens.save(row);
    }

    private String newOpaqueToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
