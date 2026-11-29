package github.angellarios.chatbotai.scheduler;

import github.angellarios.chatbotai.config.QueueProperties;
import github.angellarios.chatbotai.service.queue.JobQueueService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls the job table. Several instances can run it at once: {@code SKIP LOCKED} gives each its own jobs. */
@Component
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class JobWorker {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);

    private final JobQueueService queue;
    private final QueueProperties properties;

    public JobWorker(JobQueueService queue, QueueProperties properties) {
        this.queue = queue;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.queue.poll-interval:500ms}")
    public void poll() {
        if (properties.mode() != QueueProperties.Mode.durable) {
            return;
        }
        try {
            queue.runDue();
        } catch (RuntimeException e) {
            log.error("Job worker poll failed", e); // the next poll tries again
        }
    }
}
