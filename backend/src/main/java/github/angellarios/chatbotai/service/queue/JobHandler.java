package github.angellarios.chatbotai.service.queue;

/**
 * Does the work of one queue. A job can run twice (a retry, a crash after the work but before it was marked done),
 * so a handler must be idempotent.
 */
public interface JobHandler<T> {

    String queue();

    Class<T> payloadType();

    /** Throwing makes the queue retry the job later (until {@link #maxAttempts()}). */
    void handle(T payload) throws Exception;

    /** How many times a job is tried before it is kept as FAILED. */
    default int maxAttempts() {
        return 4;
    }
}
