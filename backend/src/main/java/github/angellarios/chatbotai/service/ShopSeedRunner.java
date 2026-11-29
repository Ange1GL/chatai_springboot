package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.ShopSeedProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Runs the shop seed at startup when {@code app.seed.shop.enabled=true}. Safe to run every time. */
@Component
@ConditionalOnProperty(prefix = "app.seed.shop", name = "enabled", havingValue = "true")
public class ShopSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ShopSeedRunner.class);

    private final ShopSeeder seeder;
    private final ShopSeedProperties properties;

    public ShopSeedRunner(ShopSeeder seeder, ShopSeedProperties properties) {
        this.seeder = seeder;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        ShopSeeder.Result result = seeder.seed(properties.name());
        log.info("Shop seed done: settings {}, {} services created, {} opening hours created",
                result.settingsCreated() ? "created" : "kept", result.servicesCreated(), result.hoursCreated());
        if (result.servicesCreated() > 0) {
            log.info("The prices are examples: set the real ones with PATCH /admin/services/{id}");
        }
    }
}
