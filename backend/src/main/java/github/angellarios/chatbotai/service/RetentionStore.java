package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.RetentionProperties;
import github.angellarios.chatbotai.repository.AuthAuditLogRepository;
import github.angellarios.chatbotai.repository.ConversationMessageRepository;
import github.angellarios.chatbotai.repository.JobRepository;
import github.angellarios.chatbotai.repository.ProcessedMessageRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The deleting side of the retention run: one short transaction per step. It is a separate bean from {@link RetentionService}
 * because a call from one method of a class to another goes around Spring's proxy, and the transaction would not start.
 */
@Service
public class RetentionStore {

    private final RetentionProperties properties;
    private final ProcessedMessageRepository processed;
    private final JobRepository jobs;
    private final ConversationMessageRepository messages;
    private final AuthAuditLogRepository authAudit;

    public RetentionStore(RetentionProperties properties, ProcessedMessageRepository processed, JobRepository jobs, ConversationMessageRepository messages,
                          AuthAuditLogRepository authAudit) {
        this.properties = properties;
        this.processed = processed;
        this.jobs = jobs;
        this.messages = messages;
        this.authAudit = authAudit;
    }

    @Transactional
    public int deleteProcessed(Instant now) {
        return processed.deleteOlderThan(now.minus(properties.processedMessages()));
    }

    @Transactional
    public int deleteFailedJobs(Instant now) {
        return jobs.deleteFailedOlderThan(now.minus(properties.failedJobs()));
    }

    @Transactional
    public int deleteHistory(Instant now) {
        return messages.deleteOlderThan(now.minus(properties.conversationMessages()));
    }

    @Transactional
    public int deleteAuth(Instant now) {
        return authAudit.deleteOlderThan(now.minus(properties.authAudit()));
    }
}
