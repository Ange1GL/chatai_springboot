package github.angellarios.chatbotai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** {@code app.seed.shop.*}: whether to create the starting shop data at startup (on in dev, off in production). */
@ConfigurationProperties("app.seed.shop")
public record ShopSeedProperties(@DefaultValue("false") boolean enabled, @DefaultValue("Barbería") String name) {
}
