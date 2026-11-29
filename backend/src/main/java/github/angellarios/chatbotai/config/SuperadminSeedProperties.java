package github.angellarios.chatbotai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** The first superadmin (RN-47). Only used by SuperadminSeeder, and only when an email is set. */
@ConfigurationProperties("app.seed.superadmin")
public record SuperadminSeedProperties(String email, String password, String fullName) {
}
