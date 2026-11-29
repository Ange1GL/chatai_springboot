package github.angellarios.chatbotai.config;

import github.angellarios.chatbotai.model.UserRole;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code app.seed.dev-users[n].*}: ready-made users for a LOCAL development database. Only read by the {@code dev} profile, and the
 * passwords come from {@code .env} (never committed), not from this repository.
 */
@ConfigurationProperties("app.seed")
public record DevUsersSeedProperties(@DefaultValue List<DevUser> devUsers) {

    /** @param email the login (this app logs in with an email, there is no separate username) */
    public record DevUser(String email, String fullName, UserRole role, String password) {

        @Override
        public String toString() {
            return "DevUser[email=" + email + ", role=" + role + ", password=***]";
        }
    }
}
