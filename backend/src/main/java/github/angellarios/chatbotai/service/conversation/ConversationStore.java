package github.angellarios.chatbotai.service.conversation;

import github.angellarios.chatbotai.model.ConversationEntity;
import github.angellarios.chatbotai.model.ConversationMessageEntity;
import github.angellarios.chatbotai.model.MessageDirection;
import github.angellarios.chatbotai.repository.ConversationMessageRepository;
import github.angellarios.chatbotai.repository.ConversationRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The database side of the conversation: each method is one short transaction, and none of them calls anything slow. */
@Service
public class ConversationStore {

    private static final int MAX_BODY_CHARS = 2000;

    private final ConversationRepository conversations;
    private final ConversationMessageRepository messages;

    public ConversationStore(ConversationRepository conversations, ConversationMessageRepository messages) {
        this.conversations = conversations;
        this.messages = messages;
    }

    @Transactional
    public ConversationEntity getOrCreate(Long customerId) {
        conversations.insertIfMissing(customerId);
        return conversations.findByCustomerId(customerId).orElseThrow(() -> new IllegalStateException("conversation could not be created"));
    }

    @Transactional
    public void save(Long conversationId, ConversationState state, Instant now) {
        ConversationEntity row = conversations.findById(conversationId).orElseThrow();
        row.setStep(state.step());
        row.setSelectedServiceId(state.selectedServiceId());
        row.setSelectedDate(state.selectedDate());
        row.setActiveAppointmentId(state.activeAppointmentId());
        row.setRescheduleAppointmentId(state.rescheduleAppointmentId());
        row.setFailedAttempts(state.failedAttempts());
        row.setLastMessageAt(now);
        conversations.save(row);
    }

    @Transactional
    public void appendMessage(Long conversationId, MessageDirection direction, String body) {
        ConversationMessageEntity row = new ConversationMessageEntity();
        row.setConversationId(conversationId);
        row.setDirection(direction);
        row.setBody(body.length() > MAX_BODY_CHARS ? body.substring(0, MAX_BODY_CHARS) : body);
        messages.save(row);
    }

    /** A stored message of the history. */
    public record StoredMessage(MessageDirection direction, String body, Instant createdAt) {
    }

    /** The last {@code limit} messages, oldest first: what the AI receives besides the state (RN-32). */
    @Transactional(readOnly = true)
    public List<StoredMessage> recentMessages(Long conversationId, int limit) {
        List<StoredMessage> rows = new ArrayList<>(messages.findByConversationIdOrderByCreatedAtDescIdDesc(conversationId, Limit.of(limit)).stream()
                .map(m -> new StoredMessage(m.getDirection(), m.getBody(), m.getCreatedAt())).toList());
        Collections.reverse(rows);
        return rows;
    }
}
