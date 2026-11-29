package github.angellarios.chatbotai.scheduler;

import github.angellarios.chatbotai.service.BookingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * RN-22: every minute, holds past their expiry become EXPIRED.
 *
 * <p>The sweep is only housekeeping: availability and confirmation already ignore holds past their
 * {@code expires_at}. It is one idempotent UPDATE, so several instances running it at once do no harm and no
 * distributed lock is needed.
 */
@Component
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class ExpireHoldsJob {

    private static final Logger log = LoggerFactory.getLogger(ExpireHoldsJob.class);

    private final BookingService booking;

    public ExpireHoldsJob(BookingService booking) {
        this.booking = booking;
    }

    @Scheduled(cron = "0 * * * * *")
    public void run() {
        int expired = booking.expireStaleHolds();
        if (expired > 0) {
            log.info("Expired stale holds: {}", expired);
        }
    }
}
