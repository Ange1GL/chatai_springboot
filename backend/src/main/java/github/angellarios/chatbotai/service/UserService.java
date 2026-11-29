package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.request.CreateUserRequest;
import github.angellarios.chatbotai.dto.request.ResetPasswordRequest;
import github.angellarios.chatbotai.dto.request.UpdateUserRequest;
import github.angellarios.chatbotai.dto.response.UserPageResponse;
import github.angellarios.chatbotai.dto.response.UserResponse;
import github.angellarios.chatbotai.exception.ConflictException;
import github.angellarios.chatbotai.exception.ForbiddenOperationException;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.mapper.UserMapper;
import github.angellarios.chatbotai.model.AuthEvent;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.UserRepository;
import github.angellarios.chatbotai.util.RequestContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-47, RN-53: only a SUPERADMIN manages users; users are disabled, never deleted. */
@Service
public class UserService {

    private final UserRepository users;
    private final PasswordService passwords;
    private final TokenService tokens;
    private final AuthAuditService audit;
    private final UserMapper mapper;

    public UserService(UserRepository users, PasswordService passwords, TokenService tokens, AuthAuditService audit,
                       UserMapper mapper) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.audit = audit;
        this.mapper = mapper;
    }

    /** RN-47, RN-55: a new user gets a temporary password and must change it at the first login. */
    @Transactional
    public UserResponse create(Long actorId, CreateUserRequest request, RequestContext context) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByEmail(email).isPresent()) {
            throw new ConflictException("EMAIL_ALREADY_REGISTERED", "Email already registered");
        }
        UserEntity user = new UserEntity();
        user.setEmail(email);
        user.setFullName(request.fullName().trim());
        user.setRole(request.role());
        user.setPasswordHash(passwords.hash(request.temporaryPassword()));
        user.setMustChangePassword(true);
        user.setCreatedBy(actorId);
        UserEntity saved;
        try {
            saved = users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // two requests created the same email at once: the unique constraint decides
            throw new ConflictException("EMAIL_ALREADY_REGISTERED", "Email already registered");
        }
        audit.record(AuthEvent.USER_CREATED, saved.getId(), actorId, null, context, Map.of("role", saved.getRole().name()));
        return mapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public UserPageResponse list(int limit, String cursor) {
        List<UserEntity> rows = users.findPage(cursor, Limit.of(limit + 1));
        List<UserEntity> page = rows.subList(0, Math.min(limit, rows.size()));
        String next = rows.size() > limit ? page.getLast().getEmail() : null;
        return new UserPageResponse(page.stream().map(mapper::toResponse).toList(), next);
    }

    /** RN-53: never the last active superadmin, never yourself; disabling or a profile change ends every session. */
    @Transactional
    public UserResponse update(Long actorId, Long id, UpdateUserRequest request, RequestContext context) {
        // locks the active superadmins, so concurrent changes are serialized
        List<UserEntity> activeSuperadmins = users.lockActiveSuperadmins();
        UserEntity target = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User"));

        boolean disabling = Boolean.FALSE.equals(request.active()) && target.isActive();
        boolean enabling = Boolean.TRUE.equals(request.active()) && !target.isActive();
        boolean changingRole = request.role() != null && request.role() != target.getRole();

        if (actorId.equals(id) && (disabling || changingRole)) {
            throw new ForbiddenOperationException("You cannot disable yourself or change your own profile");
        }
        boolean losesSuperadmin = target.getRole() == UserRole.SUPERADMIN && target.isActive()
                && (disabling || (changingRole && request.role() == UserRole.ADMIN));
        if (losesSuperadmin && activeSuperadmins.size() <= 1) {
            throw new ConflictException("LAST_SUPERADMIN", "The last active superadmin cannot be disabled or demoted");
        }

        List<AuthEvent> events = new ArrayList<>();
        if (disabling) events.add(AuthEvent.USER_DISABLED);
        if (enabling) events.add(AuthEvent.USER_ENABLED);
        if (changingRole) events.add(AuthEvent.ROLE_CHANGED);
        if (request.fullName() != null && !request.fullName().trim().equals(target.getFullName())) {
            events.add(AuthEvent.USER_UPDATED);
        }

        if (request.fullName() != null) target.setFullName(request.fullName().trim());
        if (request.role() != null) target.setRole(request.role());
        if (request.active() != null) target.setActive(request.active());
        UserEntity saved = users.saveAndFlush(target);

        if (disabling || changingRole) {
            tokens.revokeAllForUser(id);
        }
        for (AuthEvent event : events) {
            audit.record(event, id, actorId, null, context, null);
        }
        return mapper.toResponse(saved);
    }

    /** RN-47: sets a new temporary password; the user must change it at the next login. */
    @Transactional
    public void resetPassword(Long actorId, Long id, ResetPasswordRequest request, RequestContext context) {
        UserEntity user = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User"));
        user.setPasswordHash(passwords.hash(request.temporaryPassword()));
        user.setMustChangePassword(true);
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        users.save(user);
        tokens.revokeAllForUser(id);
        audit.record(AuthEvent.PASSWORD_CHANGED, id, actorId, null, context, Map.of("reset", true));
    }
}
