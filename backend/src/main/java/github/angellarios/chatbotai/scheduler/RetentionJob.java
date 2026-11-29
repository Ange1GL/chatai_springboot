package github.angellarios.chatbotai.scheduler;

import github.angellarios.chatbotai.service.RetentionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every night: deletes personal data that is past its retention time (see {@code app.retention.*}). Idempotent. */
@Component
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class RetentionJob {

    private final RetentionService retention;

    public RetentionJob(RetentionService retention) {
        this.retention = retention;
    }

    /** 03:15 in the shop's time zone (America/Mexico_City), when nobody is writing. */
    @Scheduled(cron = "0 15 3 * * *", zone = "America/Mexico_City")
    public void run() {
        retention.run();
    }
}
