package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.SuperadminSeedProperties;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.UserRepository;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * RN-47: the first SUPERADMIN is created at startup from {@code app.seed.superadmin.*} (environment variables
 * APP_SEED_SUPERADMIN_EMAIL / _PASSWORD / _FULL_NAME), never through an endpoint. It does nothing once any
 * superadmin exists, and the user must change the password at the first login (RN-55).
 */
@Component
@ConditionalOnProperty(prefix = "app.seed.superadmin", name = "email")
public class SuperadminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SuperadminSeeder.class);

    private final SuperadminSeedProperties properties;
    private final UserRepository users;
    private final PasswordService passwords;

    public SuperadminSeeder(SuperadminSeedProperties properties, UserRepository users, PasswordService passwords) {
        this.properties = properties;
        this.users = users;
        this.passwords = passwords;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.existsByRole(UserRole.SUPERADMIN)) {
            return;
        }
        String password = properties.password();
        if (password == null || password.length() < 12) {
            throw new IllegalStateException("app.seed.superadmin.password is required and needs at least 12 characters");
        }
        UserEntity user = new UserEntity();
        user.setEmail(properties.email().trim().toLowerCase(Locale.ROOT));
        user.setFullName(properties.fullName() == null || properties.fullName().isBlank() ? "Superadmin" : properties.fullName().trim());
        user.setRole(UserRole.SUPERADMIN);
        user.setPasswordHash(passwords.hash(password));
        user.setMustChangePassword(true);
        users.save(user);
        log.info("First superadmin created (the password must be changed at the first login)");
    }
}
