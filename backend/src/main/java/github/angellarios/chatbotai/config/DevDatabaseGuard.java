package github.angellarios.chatbotai.config;

import java.net.URI;
import java.util.Set;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/**
 * The {@code dev} profile migrates and writes to its database at startup, and reads {@code DB_URL}, a variable name that may already
 * exist on a machine for another project. So in dev the app refuses to start unless the database host is local. It runs when the
 * datasource settings are bound, before the pool opens or Flyway touches anything.
 */
@Configuration(proxyBeanMethods = false)
@Profile("dev")
public class DevDatabaseGuard {

    static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1", "host.docker.internal");

    @Bean
    static BeanPostProcessor devDatabaseMustBeLocal(Environment environment) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSourceProperties properties
                        && !environment.getProperty("app.dev.allow-remote-database", Boolean.class, false)) {
                    check(properties.getUrl());
                }
                return bean;
            }
        };
    }

    /** Throws unless a {@code jdbc:postgresql://host...} URL points at this machine. The URL is never printed in full (it may carry a password). */
    static void check(String jdbcUrl) {
        String host = hostOf(jdbcUrl);
        if (host == null || !LOCAL_HOSTS.contains(host.toLowerCase())) {
            throw new IllegalStateException("The dev profile only runs against a local database (localhost, 127.0.0.1, host.docker.internal), but the "
                    + "datasource host is '" + host + "'. A DB_URL from another project may be set on this machine. Fix DB_URL (backend_java/.env), "
                    + "or set app.dev.allow-remote-database=true if you really want to migrate that database.");
        }
    }

    static String hostOf(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:")) {
            return null;
        }
        try {
            return URI.create(jdbcUrl.substring("jdbc:".length())).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
