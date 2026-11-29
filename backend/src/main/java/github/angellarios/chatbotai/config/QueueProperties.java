package github.angellarios.chatbotai.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code app.queue.*}.
 *
 * @param mode           {@code durable} (default): jobs are stored and a worker runs them, with retries.
 *                       {@code inline}: {@code enqueue} runs the handler right away in the caller's thread
 *                       (tests, or quick local work); a failure reaches the caller and nothing is stored.
 * @param pollInterval   how often the worker looks for due jobs
 * @param batchSize      jobs claimed per poll
 * @param lease          how long a claimed job is reserved; a crashed worker's job is retried after it
 * @param retryBase      first retry delay; it doubles with each attempt
 */
@Validated
@ConfigurationProperties("app.queue")
public record QueueProperties(
        @NotNull @DefaultValue("durable") Mode mode,
        @NotNull @DefaultValue("500ms") Duration pollInterval,
        @Min(1) @DefaultValue("10") int batchSize,
        @NotNull @DefaultValue("2m") Duration lease,
        @NotNull @DefaultValue("5s") Duration retryBase) {

    public enum Mode {
        durable,
        inline
    }
}
