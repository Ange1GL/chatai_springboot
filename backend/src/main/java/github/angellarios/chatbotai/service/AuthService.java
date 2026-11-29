package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.request.ChangePasswordRequest;
import github.angellarios.chatbotai.dto.request.LoginRequest;
import github.angellarios.chatbotai.dto.response.AuthResponse;
import github.angellarios.chatbotai.dto.response.TokenResponse;
import github.angellarios.chatbotai.dto.response.UserResponse;
import github.angellarios.chatbotai.exception.InvalidCredentialsException;
import github.angellarios.chatbotai.mapper.UserMapper;
import github.angellarios.chatbotai.model.AuthEvent;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.repository.UserRepository;
import github.angellarios.chatbotai.util.RequestContext;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-48..50, RN-55: login, token refresh, logout and the user's own password. */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordService passwords;
    private final TokenService tokens;
    private final AuthAuditService audit;
    private final UserMapper mapper;
    private final LoginAttemptService attempts;
    private final Clock clock;

    public AuthService(UserRepository users, PasswordService passwords, TokenService tokens, AuthAuditService audit,
                       UserMapper mapper, LoginAttemptService attempts, Clock clock) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.audit = audit;
        this.mapper = mapper;
        this.attempts = attempts;
        this.clock = clock;
    }

    /**
     * RN-48, RN-50: every failure (unknown email, wrong password, disabled, locked) returns the same generic
     * 401, and a hash is always computed so the response time does not reveal which one it was.
     *
     * <p>Not transactional as a whole: the failed-attempt counter and the audit row must stay saved even
     * though the method ends by throwing.
     */
    public AuthResponse login(LoginRequest request, RequestContext context) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        Instant now = clock.instant();
        Optional<UserEntity> found = users.findByEmail(email);

        boolean locked = found.map(u -> u.getLockedUntil() != null && u.getLockedUntil().isAfter(now)).orElse(false);
        boolean passwordOk = found.isPresent() && !locked
                ? passwords.verify(found.get().getPasswordHash(), request.password())
                : passwords.verifyDummy(request.password());

        if (found.isEmpty() || locked || !passwordOk || !found.get().isActive()) {
            recordFailure(found, locked, passwordOk, email, context, now);
            throw new InvalidCredentialsException();
        }

        UserEntity user = found.get();
        attempts.recordSuccess(user.getId(), now);
        TokenResponse pair = tokens.issue(user.getId(), context);
        audit.record(AuthEvent.LOGIN_SUCCESS, user.getId(), null, email, context, null);
        return AuthResponse.of(pair, mapper.toResponse(users.findById(user.getId()).orElse(user)));
    }

    private void recordFailure(Optional<UserEntity> found, boolean locked, boolean passwordOk, String email,
                               RequestContext context, Instant now) {
        if (found.isPresent() && locked) {
            audit.record(AuthEvent.LOGIN_LOCKED, found.get().getId(), null, email, context, null);
        } else if (found.isPresent() && !passwordOk) {
            Long id = found.get().getId();
            boolean nowLocked = attempts.recordFailure(id, now);
            audit.record(nowLocked ? AuthEvent.LOGIN_LOCKED : AuthEvent.LOGIN_FAILED, id, null, email, context, null);
        } else {
            // unknown email, or a disabled user with the right password
            audit.record(AuthEvent.LOGIN_FAILED, found.map(UserEntity::getId).orElse(null), null, email, context, null);
        }
    }

    /** RN-49: rotates the refresh token; presenting a spent one revokes the whole login. */
    public TokenResponse refresh(String refreshToken, RequestContext context) {
        TokenService.RotateResult result = tokens.rotate(refreshToken, context);
        return switch (result) {
            case TokenService.RotateResult.Reuse reuse -> {
                audit.record(AuthEvent.TOKEN_REUSE_DETECTED, reuse.userId(), null, null, context, null);
                throw new InvalidCredentialsException();
            }
            case TokenService.RotateResult.Invalid ignored -> throw new InvalidCredentialsException();
            case TokenService.RotateResult.Rotated rotated -> {
                Optional<UserEntity> user = users.findById(rotated.userId());
                if (user.isEmpty() || !user.get().isActive()) {
                    tokens.revokeAllForUser(rotated.userId());
                    throw new InvalidCredentialsException();
                }
                audit.record(AuthEvent.TOKEN_REFRESHED, rotated.userId(), null, null, context, null);
                yield tokens.pair(rotated.userId(), rotated.refreshToken());
            }
        };
    }

    public void logout(Long userId, String refreshToken, RequestContext context) {
        tokens.revokeFamilyOf(refreshToken, userId);
        audit.record(AuthEvent.LOGOUT, userId, context);
    }

    /** Logout identified by the refresh token only (cookie flow). An unknown or already revoked token is not an error. */
    public void logout(String refreshToken, RequestContext context) {
        tokens.revokeFamilyOf(refreshToken).ifPresent(userId -> audit.record(AuthEvent.LOGOUT, userId, context));
    }

    /** RN-48, RN-55: ends every other session and returns a fresh token pair. */
    @Transactional
    public AuthResponse changePassword(Long userId, ChangePasswordRequest request, RequestContext context) {
        UserEntity user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (!passwords.verify(user.getPasswordHash(), request.currentPassword())) {
            throw new InvalidCredentialsException();
        }
        user.setPasswordHash(passwords.hash(request.newPassword()));
        user.setMustChangePassword(false);
        users.save(user);
        tokens.revokeAllForUser(userId);
        TokenResponse pair = tokens.issue(userId, context);
        audit.record(AuthEvent.PASSWORD_CHANGED, userId, userId, null, context, null);
        return AuthResponse.of(pair, mapper.toResponse(user));
    }

    @Transactional(readOnly = true)
    public UserResponse me(Long userId) {
        return users.findById(userId).map(mapper::toResponse).orElseThrow(InvalidCredentialsException::new);
    }
}

