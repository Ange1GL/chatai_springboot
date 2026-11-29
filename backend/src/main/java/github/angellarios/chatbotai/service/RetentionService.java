package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.RetentionProperties;
import github.angellarios.chatbotai.repository.CustomerRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The nightly clean-up that keeps personal data only as long as it is needed. Every step is idempotent, so running it twice
 * or on two instances at once is harmless, and each step is its own short transaction ({@link RetentionStore},
 * {@link CustomerPrivacyService}): one failing step does not stop the others. Appointments and the blacklist are NOT purged
 * here: they are the shop's records. Deliberately not transactional itself.
 */
@Service
public class RetentionService {

    private static final Logger log = LoggerFactory.getLogger(RetentionService.class);

    /** What one run removed. */
    public record Result(int processedMessages, int failedJobs, int conversationMessages, int authAudit, int customersAnonymized) {
    }

    private final RetentionProperties properties;
    private final RetentionStore store;
    private final CustomerRepository customers;
    private final CustomerPrivacyService privacy;
    private final Clock clock;

    public RetentionService(RetentionProperties properties, RetentionStore store, CustomerRepository customers, CustomerPrivacyService privacy, Clock clock) {
        this.properties = properties;
        this.store = store;
        this.customers = customers;
        this.privacy = privacy;
        this.clock = clock;
    }

    public Result run() {
        return run(clock.instant());
    }

    public Result run(Instant now) {
        Result result = new Result(
                step("processed messages", () -> store.deleteProcessed(now)),
                step("failed jobs", () -> store.deleteFailedJobs(now)),
                step("chat history", () -> store.deleteHistory(now)),
                step("login records", () -> store.deleteAuth(now)),
                step("inactive customers", () -> anonymizeInactive(now)));
        log.info("Retention run: {}", result);
        return result;
    }

    /** One customer per transaction (the privacy service's own), so a single failure leaves the rest done. */
    private int anonymizeInactive(Instant now) {
        List<Long> ids = customers.findInactiveIds(now.minus(properties.inactiveCustomers()), properties.inactiveBatch());
        int done = 0;
        for (Long id : ids) {
            try {
                privacy.anonymize(id);
                done++;
            } catch (RuntimeException e) {
                log.warn("Could not anonymize customer {}: {}", id, e.toString());
            }
        }
        return done;
    }

    private static int step(String what, IntSupplier work) {
        try {
            return work.getAsInt();
        } catch (RuntimeException e) {
            log.error("Retention step '{}' failed: {}", what, e.toString());
            return 0;
        }
    }
}
