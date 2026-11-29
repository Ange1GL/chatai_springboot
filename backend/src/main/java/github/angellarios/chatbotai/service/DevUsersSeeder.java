package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.DevUsersSeedProperties;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.repository.UserRepository;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the users listed in {@code app.seed.dev-users} when their email does not exist yet, so a local development database always
 * has someone to log in with. It exists ONLY in the {@code dev} profile (never in prod) and never changes an existing user.
 *
 * <p>These users are not forced to change their password at the first login, and the password policy (12 characters) is NOT applied
 * here: this is a throwaway local database. In any shared or real environment users are created through {@code POST /admin/users}.
 */
@Component
@Profile("dev")
public class DevUsersSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevUsersSeeder.class);

    private final DevUsersSeedProperties properties;
    private final UserRepository users;
    private final PasswordService passwords;

    public DevUsersSeeder(DevUsersSeedProperties properties, UserRepository users, PasswordService passwords) {
        this.properties = properties;
        this.users = users;
        this.passwords = passwords;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (DevUsersSeedProperties.DevUser wanted : properties.devUsers()) {
            if (wanted.email() == null || wanted.password() == null || wanted.role() == null) {
                throw new IllegalStateException("each app.seed.dev-users entry needs email, role and password");
            }
            String email = wanted.email().trim().toLowerCase(Locale.ROOT);
            if (users.findByEmail(email).isPresent()) {
                continue;
            }
            UserEntity user = new UserEntity();
            user.setEmail(email);
            user.setFullName(wanted.fullName() == null || wanted.fullName().isBlank() ? email : wanted.fullName().trim());
            user.setRole(wanted.role());
            user.setPasswordHash(passwords.hash(wanted.password()));
            user.setMustChangePassword(false);
            users.save(user);
            log.info("Dev user created: {} ({})", email, wanted.role());
        }
    }
}
