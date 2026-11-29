package github.angellarios.chatbotai.service.assistant;

import github.angellarios.chatbotai.model.AiUsageEntity;
import github.angellarios.chatbotai.repository.AiUsageRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-33: what the model costs, per conversation and per day. */
@Service
public class AiUsageService {

    private final AiUsageRepository usage;

    public AiUsageService(AiUsageRepository usage) {
        this.usage = usage;
    }

    @Transactional
    public void record(Long conversationId, String model, int inputTokens, int outputTokens) {
        AiUsageEntity row = new AiUsageEntity();
        row.setConversationId(conversationId);
        row.setModel(model);
        row.setInputTokens(Math.max(0, inputTokens));
        row.setOutputTokens(Math.max(0, outputTokens));
        usage.save(row);
    }

    @Transactional(readOnly = true)
    public long tokensSince(Instant since) {
        return usage.tokensSince(since);
    }
}
