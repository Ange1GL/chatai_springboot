package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.config.QueueProperties;
import github.angellarios.chatbotai.scheduler.JobWorker;
import github.angellarios.chatbotai.service.queue.JobHandler;
import github.angellarios.chatbotai.service.queue.JobQueueService;
import github.angellarios.chatbotai.service.queue.JobStore;
import github.angellarios.chatbotai.service.queue.Queues;
import github.angellarios.chatbotai.service.whatsapp.OutboundMessage;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** The durable queue on PostgreSQL: stored, leased, retried with a growing delay, never run twice at once. */
@TestPropertySource(properties = {"app.queue.mode=durable", "app.queue.retry-base=1s"})
@Import(JobQueueTest.TestHandlers.class)
class JobQueueTest extends ApiTestSupport {

    record Ping(String id) {
    }

    /** A handler the test controls: it records what it ran and fails the first N times for chosen ids. */
    static class RecordingHandler implements JobHandler<Ping> {
        final List<String> handled = new CopyOnWriteArrayList<>();
        final Map<String, Integer> failuresLeft = new ConcurrentHashMap<>();

        @Override
        public String queue() {
            return "test-queue";
        }

        @Override
        public Class<Ping> payloadType() {
            return Ping.class;
        }

        @Override
        public int maxAttempts() {
            return 3;
        }

        @Override
        public void handle(Ping payload) {
            if (failuresLeft.merge(payload.id(), -1, Integer::sum) >= 0) {
                throw new IllegalStateException("boom " + payload.id());
            }
            handled.add(payload.id());
        }
    }

    @TestConfiguration
    static class TestHandlers {
        @Bean
        RecordingHandler recordingHandler() {
            return new RecordingHandler();
        }
    }

    @MockitoBean
    WhatsAppClient whatsApp;

    @Autowired
    JobQueueService queue;
    @Autowired
    JobStore store;
    @Autowired
    RecordingHandler handler;
    @Autowired
    QueueProperties properties;

    @BeforeEach
    void setUp() {
        jdbc.execute("truncate table job restart identity");
        handler.handled.clear();
        handler.failuresLeft.clear();
    }

    private int jobs() {
        return jdbc.queryForObject("select count(*) from job", Integer.class);
    }

    private void makeDueNow() {
        jdbc.update("update job set run_at = now() - interval '1 second', locked_until = null");
    }

    @Test
    void enqueueStoresTheJobAndDoesNotRunItInTheCallersThread() {
        queue.enqueue("test-queue", new Ping("a"));
        assertThat(handler.handled).isEmpty();
        var row = jdbc.queryForMap("select queue, status, attempts, max_attempts, payload->>'id' as id from job");
        assertThat(row).containsEntry("queue", "test-queue").containsEntry("status", "PENDING").containsEntry("id", "a");
        assertThat(((Number) row.get("attempts")).intValue()).isZero();
        assertThat(((Number) row.get("max_attempts")).intValue()).isEqualTo(3);
    }

    @Test
    void aWorkerRunsTheJobAndRemovesIt() {
        queue.enqueue("test-queue", new Ping("a"));
        assertThat(queue.runDue()).isEqualTo(1);
        assertThat(handler.handled).containsExactly("a");
        assertThat(jobs()).isZero();
        assertThat(queue.runDue()).isZero();   // nothing left, nothing runs twice
    }

    @Test
    void aJobScheduledForLaterIsLeftAlone() {
        queue.enqueue("test-queue", new Ping("later"));
        jdbc.update("update job set run_at = now() + interval '1 hour'");
        assertThat(queue.runDue()).isZero();
        assertThat(handler.handled).isEmpty();
        assertThat(jobs()).isEqualTo(1);
    }

    @Test
    void aFailedJobIsRetriedLaterNotAtOnce() {
        handler.failuresLeft.put("a", 1);
        queue.enqueue("test-queue", new Ping("a"));

        assertThat(queue.runDue()).isEqualTo(1);            // fails
        var row = jdbc.queryForMap("select status, attempts, last_error, locked_until, run_at > now() as in_future from job");
        assertThat(row).containsEntry("status", "PENDING").containsEntry("in_future", true);
        assertThat(((Number) row.get("attempts")).intValue()).isEqualTo(1);
        assertThat(row.get("last_error").toString()).contains("boom a");
        assertThat(row.get("locked_until")).isNull();

        assertThat(queue.runDue()).isZero();                // the delay has not passed
        makeDueNow();
        assertThat(queue.runDue()).isEqualTo(1);            // second attempt succeeds
        assertThat(handler.handled).containsExactly("a");
        assertThat(jobs()).isZero();
    }

    @Test
    void theRetryDelayDoublesWithEachAttempt() {
        handler.failuresLeft.put("a", 10);
        queue.enqueue("test-queue", new Ping("a"));
        queue.runDue();
        double first = jdbc.queryForObject("select extract(epoch from (run_at - now()))::float8 from job", Double.class);
        makeDueNow();
        queue.runDue();
        double second = jdbc.queryForObject("select extract(epoch from (run_at - now()))::float8 from job", Double.class);
        // The JVM clock and the database clock (Docker/WSL) may differ by a second, so only the difference between the two
        // delays is checked: retry-base is 1 s, the second delay is 2 s, so they are about 1 s apart.
        assertThat(second - first).isBetween(0.3, 1.7);
        assertThat(second).isGreaterThan(first);
    }

    @Test
    void afterTheLastAttemptTheJobIsKeptAsFailedAndNeverRunAgain() {
        handler.failuresLeft.put("a", 10);
        queue.enqueue("test-queue", new Ping("a"));
        for (int i = 0; i < 3; i++) {
            makeDueNow();
            queue.runDue();
        }
        var row = jdbc.queryForMap("select status, attempts, last_error from job");
        assertThat(row).containsEntry("status", "FAILED");
        assertThat(((Number) row.get("attempts")).intValue()).isEqualTo(3);
        assertThat(row.get("last_error").toString()).contains("boom a");
        makeDueNow();
        assertThat(queue.runDue()).isZero();
        assertThat(handler.handled).isEmpty();
    }

    @Test
    void aJobBeingRunIsLeasedSoAnotherWorkerDoesNotTakeIt() {
        queue.enqueue("test-queue", new Ping("a"));
        Instant now = Instant.now();
        assertThat(store.claimDue(now, Duration.ofMinutes(2), 10)).hasSize(1);
        assertThat(store.claimDue(now, Duration.ofMinutes(2), 10)).isEmpty();   // still leased
    }

    @Test
    void aCrashedWorkersJobIsPickedUpAgainWhenItsLeaseRunsOutAndTheAttemptCounts() {
        queue.enqueue("test-queue", new Ping("a"));
        store.claimDue(Instant.now(), Duration.ofMinutes(2), 10);          // a worker takes it and "crashes"
        jdbc.update("update job set locked_until = now() - interval '1 second'");
        var again = store.claimDue(Instant.now(), Duration.ofMinutes(2), 10);
        assertThat(again).hasSize(1);
        assertThat(again.getFirst().getAttempts()).isEqualTo(2);           // the lost attempt was counted
    }

    @Test
    void fourWorkersAtTheSameTimeRunEachOfThirtyJobsExactlyOnce() throws Exception {
        for (int i = 0; i < 30; i++) {
            queue.enqueue("test-queue", new Ping("job-" + i));
        }
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int w = 0; w < 4; w++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    while (queue.runDue() > 0) {
                        // keep polling until nothing is due
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertThat(handler.handled).hasSize(30).doesNotHaveDuplicates();
        assertThat(jobs()).isZero();
    }

    @Test
    void theWorkerPollRunsDueJobsInDurableMode() {
        queue.enqueue("test-queue", new Ping("a"));
        new JobWorker(queue, properties).poll();
        assertThat(handler.handled).containsExactly("a");
    }

    @Test
    void inInlineModeThePollDoesNothing() {
        queue.enqueue("test-queue", new Ping("a"));
        QueueProperties inline = new QueueProperties(QueueProperties.Mode.inline, Duration.ofMillis(500), 10, Duration.ofMinutes(2), Duration.ofSeconds(5));
        new JobWorker(queue, inline).poll();
        assertThat(handler.handled).isEmpty();
    }

    @Test
    void aQueueNobodyHandlesIsRefusedAtOnceNotLostLater() {
        assertThatThrownBy(() -> queue.enqueue("nobody-handles-this", new Ping("a"))).isInstanceOf(IllegalStateException.class);
        assertThat(jobs()).isZero();
    }

    @Test
    void aWhatsAppReplyKeepsEveryFieldThroughTheDatabase() {
        queue.enqueue(Queues.WHATSAPP_SEND, OutboundMessage.buttons("5215512345678", "¿Confirmas tu cita?", List.of(new ReplyButton("confirm", "Confirmar"), new ReplyButton("change", "Cambiar"))));
        assertThat(jdbc.queryForObject("select payload->>'kind' from job", String.class)).isEqualTo("BUTTONS");
        queue.runDue();
        verify(whatsApp).sendButtons(org.mockito.ArgumentMatchers.eq("5215512345678"), org.mockito.ArgumentMatchers.eq("¿Confirmas tu cita?"),
                org.mockito.ArgumentMatchers.eq(List.of(new ReplyButton("confirm", "Confirmar"), new ReplyButton("change", "Cambiar"))));
        assertThat(jobs()).isZero();
    }

    @Test
    void aFailingSendIsRetriedByItsOwnJobWithoutRepeatingAnythingElse() {
        org.mockito.Mockito.doThrow(new IllegalStateException("network down")).doNothing().when(whatsApp).sendText(any(), any());
        queue.enqueue(Queues.WHATSAPP_SEND, OutboundMessage.text("5215512345678", "Hola"));
        queue.runDue();
        assertThat(jobs()).isEqualTo(1);
        makeDueNow();
        queue.runDue();
        assertThat(jobs()).isZero();
        verify(whatsApp, org.mockito.Mockito.times(2)).sendText("5215512345678", "Hola");
    }
}

