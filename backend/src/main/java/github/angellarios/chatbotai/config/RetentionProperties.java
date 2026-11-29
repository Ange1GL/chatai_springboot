package github.angellarios.chatbotai.config;

import jakarta.validation.constraints.Min;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code app.retention.*}: how long personal data is kept (LFPDPPP: only as long as the purpose needs it). The nightly
 * job deletes what is older.
 *
 * @param processedMessages    WhatsApp message ids kept for de-duplication; Meta redelivers only within hours
 * @param failedJobs           jobs that failed for good (their payload holds a phone number and text), kept for inspection
 * @param conversationMessages chat history; the AI only reads the last few messages
 * @param authAudit            login records (IP and user agent)
 * @param inactiveCustomers    a customer with no message and no appointment for this long is anonymized
 * @param inactiveBatch        customers anonymized per night at most
 */
@Validated
@ConfigurationProperties("app.retention")
public record RetentionProperties(
        @DefaultValue("14d") Duration processedMessages,
        @DefaultValue("30d") Duration failedJobs,
        @DefaultValue("90d") Duration conversationMessages,
        @DefaultValue("365d") Duration authAudit,
        @DefaultValue("730d") Duration inactiveCustomers,
        @Min(1) @DefaultValue("200") int inactiveBatch) {
}
