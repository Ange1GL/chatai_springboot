package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.AuthProperties;
import github.angellarios.chatbotai.repository.UserRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-50: the failed-attempt counter and the lock. Each call is its own short transaction, so it survives a failed login. */
@Service
public class LoginAttemptService {

    private final UserRepository users;
    private final AuthProperties properties;

    public LoginAttemptService(UserRepository users, AuthProperties properties) {
        this.users = users;
        this.properties = properties;
    }

    /** Counts one more failure (atomically) and says whether the account is locked now. */
    @Transactional
    public boolean recordFailure(Long userId, Instant now) {
        users.recordFailedLogin(userId, now, properties.loginMaxAttempts(), now.plus(properties.loginLock()));
        return users.findById(userId).map(u -> u.getLockedUntil() != null && u.getLockedUntil().isAfter(now)).orElse(false);
    }

    @Transactional
    public void recordSuccess(Long userId, Instant now) {
        users.recordSuccessfulLogin(userId, now);
    }
}
