package github.angellarios.chatbotai.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** Everything that needs "now" takes this Clock, so tests can fix the time. Instants are UTC. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
