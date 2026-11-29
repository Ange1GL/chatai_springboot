package github.angellarios.chatbotai.service.queue;

import github.angellarios.chatbotai.config.QueueProperties;
import github.angellarios.chatbotai.model.JobEntity;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.springframework.beans.factory.ObjectProvider;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Background work on PostgreSQL (no Redis). In {@code durable} mode a job is stored and a worker runs it, with
 * retries; in {@code inline} mode (tests, quick local work) the handler runs right away in the caller's thread.
 *
 * <p>This class is deliberately not transactional: a handler may call WhatsApp, and that must never happen inside a
 * database transaction. The database work is in {@link JobStore}, one short transaction per call.
 */
@Service
public class JobQueueService {

    private static final Logger log = LoggerFactory.getLogger(JobQueueService.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    /** Looked up on first use, not at construction: a handler (the conversation) itself uses this queue to send its replies. */
    private final ObjectProvider<JobHandler<?>> handlerProvider;
    private volatile Map<String, JobHandler<?>> handlers;
    private final JobStore store;
    private final JsonMapper json;
    private final QueueProperties properties;
    private final Clock clock;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public JobQueueService(ObjectProvider<JobHandler<?>> handlerProvider, JobStore store, JsonMapper json, QueueProperties properties, Clock clock) {
        this.handlerProvider = handlerProvider;
        this.store = store;
        this.json = json;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Queues {@code payload} for the queue's handler. In inline mode a failure of the handler reaches the caller.
     * The payload always goes through JSON, so what tests see is what the durable queue would store.
     */
    public void enqueue(String queue, Object payload) {
        JobHandler<?> handler = handlerFor(queue);
        Map<String, Object> asMap = json.convertValue(payload, MAP);
        if (properties.mode() == QueueProperties.Mode.inline) {
            try {
                invoke(handler, asMap);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("Job failed in queue " + queue, e);
            }
            return;
        }
        store.add(queue, asMap, handler.maxAttempts(), clock.instant());
    }

    /** One poll of the worker: claims due jobs and runs them (in parallel, on virtual threads). Returns how many ran. */
    public int runDue() {
        Instant now = clock.instant();
        List<JobEntity> due = store.claimDue(now, properties.lease(), properties.batchSize());
        List<Future<?>> running = new java.util.ArrayList<>();
        for (JobEntity job : due) {
            running.add(executor.submit(() -> execute(job)));
        }
        for (Future<?> future : running) {
            try {
                future.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (java.util.concurrent.ExecutionException e) {
                log.error("Job runner failed unexpectedly", e.getCause());
            }
        }
        return due.size();
    }

    private void execute(JobEntity job) {
        try {
            JobHandler<?> handler = handlerFor(job.getQueue());
            invoke(handler, job.getPayload());
            store.complete(job.getId());
        } catch (Exception e) {
            log.warn("Job {} on queue {} failed (attempt {} of {}): {}", job.getId(), job.getQueue(), job.getAttempts(), job.getMaxAttempts(), e.toString());
            store.fail(job.getId(), e.toString(), clock.instant(), properties.retryBase());
        }
    }

    private <T> void invoke(JobHandler<T> handler, Map<String, Object> payload) throws Exception {
        handler.handle(json.convertValue(payload, handler.payloadType()));
    }

    private Map<String, JobHandler<?>> handlers() {
        Map<String, JobHandler<?>> known = handlers;
        if (known == null) {
            Map<String, JobHandler<?>> built = new HashMap<>();
            handlerProvider.orderedStream().forEach(handler -> built.put(handler.queue(), handler));
            handlers = known = built;
        }
        return known;
    }

    @SuppressWarnings("unchecked") // the handler is looked up by queue name, and its own payload type does the conversion
    private <T> JobHandler<T> handlerFor(String queue) {
        JobHandler<?> handler = handlers().get(queue);
        if (handler == null) {
            throw new IllegalStateException("No handler registered for queue " + queue);
        }
        return (JobHandler<T>) handler;
    }
}

