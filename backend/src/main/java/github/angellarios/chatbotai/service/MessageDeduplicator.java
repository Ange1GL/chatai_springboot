package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.repository.ProcessedMessageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-25: the same webhook delivered twice is processed once. */
@Service
public class MessageDeduplicator {

    private final ProcessedMessageRepository processed;

    public MessageDeduplicator(ProcessedMessageRepository processed) {
        this.processed = processed;
    }

    /** True the first time an id is seen, false for every later delivery (also when two arrive at the same moment). */
    @Transactional
    public boolean markIfNew(String waMessageId) {
        return processed.insertIfNew(waMessageId) == 1;
    }

    /** Called when handling failed, so Meta's redelivery is processed instead of being taken for a duplicate. */
    @Transactional
    public void forget(String waMessageId) {
        processed.deleteById(waMessageId);
    }
}
