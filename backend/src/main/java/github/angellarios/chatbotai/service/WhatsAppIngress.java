package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.WhatsAppCloudProperties;
import github.angellarios.chatbotai.service.queue.JobQueueService;
import github.angellarios.chatbotai.service.queue.Queues;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessage;
import github.angellarios.chatbotai.service.whatsapp.OutboundMessage;
import github.angellarios.chatbotai.service.whatsapp.WebhookParser;
import github.angellarios.chatbotai.service.whatsapp.WebhookPayload;
import github.angellarios.chatbotai.util.PhoneNumbers;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * What happens between "Meta called us" and "200 OK". It must be fast: nothing here calls the AI or WhatsApp. The slow
 * work goes to the queue. Deliberately not transactional: each step is its own short transaction.
 *
 * <p>For each message, in order: (1) dedupe on the WhatsApp message id (RN-25); (2) the blacklist, before anything else
 * (RN-41): a blocked number never reaches the AI or the catalog, and at most one fixed notice per hour is queued
 * (RN-42, RN-44); (3) the per-number rate limit (RN-26); (4) enqueue for processing. If a step fails, the message id is
 * forgotten and the error propagates: the webhook answers 5xx and Meta delivers it again, so nothing is lost.
 */
@Service
public class WhatsAppIngress {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppIngress.class);
    private static final long UNKNOWN_AGE = -1;

    private final MessageDeduplicator deduplicator;
    private final BlacklistService blacklist;
    private final InboundRateLimiter rateLimiter;
    private final JobQueueService queue;
    private final WhatsAppCloudProperties properties;
    private final Clock clock;

    public WhatsAppIngress(MessageDeduplicator deduplicator, BlacklistService blacklist, InboundRateLimiter rateLimiter,
                           JobQueueService queue, WhatsAppCloudProperties properties, Clock clock) {
        this.deduplicator = deduplicator;
        this.blacklist = blacklist;
        this.rateLimiter = rateLimiter;
        this.queue = queue;
        this.properties = properties;
        this.clock = clock;
    }

    public void handle(WebhookPayload payload) {
        // messages meant for another number of the same Meta app are ignored; with no number set, every number is accepted
        String number = properties.phoneNumberId();
        String configuredNumber = number == null || number.isBlank() ? null : number;
        for (IncomingMessage message : WebhookParser.parse(payload, configuredNumber, clock.instant()).messages()) {
            handleMessage(message);
        }
    }

    /** Seconds between when the customer sent the message and now; a large value means a delayed or replayed delivery. */
    private long ageSeconds(IncomingMessage message) {
        if (message.sentAt() == null) {
            return UNKNOWN_AGE;
        }
        try {
            return Duration.between(Instant.parse(message.sentAt()), clock.instant()).toSeconds();
        } catch (DateTimeParseException e) {
            return UNKNOWN_AGE;
        }
    }

    private void handleMessage(IncomingMessage message) {
        // metadata only, like the reference project: never the text, and the number masked
        // Enough to explain WHY the bot answered, with no content: the kind, Meta's raw type, which of OUR reply ids was tapped,
        // the wamid of the earlier message answered (an old list?), how old the message is, and only the LENGTH of a text.
        log.info("WhatsApp message received id={} type={} rawType={} replyId={} contextId={} ageSeconds={} textLength={} from={}",
                message.waMessageId(), message.kind(), message.rawType(), message.replyId(), message.contextId(), ageSeconds(message),
                message.kind() == IncomingMessage.Kind.TEXT && message.text() != null ? message.text().length() : null,
                PhoneNumbers.mask(message.from()));
        if (!deduplicator.markIfNew(message.waMessageId())) {
            log.info("WhatsApp message ignored: already processed id={}", message.waMessageId());
            return; // RN-25: already seen
        }
        try {
            IncomingCheck check = blacklist.handleIncoming(message.from());
            switch (check) {
                case IncomingCheck.BlockedReply reply -> {
                    log.info("WhatsApp message from a blocked number: the fixed notice is queued id={}", message.waMessageId());
                    queue.enqueue(Queues.WHATSAPP_SEND, OutboundMessage.text(message.from(), reply.message()));
                }
                case IncomingCheck.BlockedSilent ignored -> log.info("WhatsApp message from a blocked number ignored (a notice already went out this hour) id={}", message.waMessageId());
                case IncomingCheck.NotBlocked ignored -> {
                    if (rateLimiter.allow(message.from())) {
                        log.info("WhatsApp message queued for the conversation id={}", message.waMessageId());
                        queue.enqueue(Queues.WHATSAPP_INCOMING, message);
                    } else {
                        // over the limit: dropped without a reply, so two bots can never keep each other talking
                        log.warn("Message dropped: rate limit for {}", PhoneNumbers.mask(message.from()));
                    }
                }
            }
        } catch (RuntimeException e) {
            deduplicator.forget(message.waMessageId());
            throw e;
        }
    }
}
