package github.angellarios.chatbotai.client.ai;

import github.angellarios.chatbotai.config.AiProperties;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * The only door to the language model (DeepSeek's API through Spring AI). Services never see Spring AI types, and
 * changing model or provider is configuration, not code.
 *
 * <p>The call is bounded by a timeout, and any failure becomes an empty answer: the conversation then continues with its
 * fixed rules. It must never be called inside a database transaction (the tools open their own short ones).
 */
@Component
public class AssistantClient {

    private static final Logger log = LoggerFactory.getLogger(AssistantClient.class);

    private final ChatClient chat;
    private final Duration timeout;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public AssistantClient(ObjectProvider<ChatModel> models, ObjectProvider<ChatClient.Builder> builder, AiProperties properties) {
        // the builder bean exists even with no model (spring.ai.model.chat=none) but cannot be created: ask for the model first
        ChatClient.Builder available = models.getIfAvailable() == null ? null : builder.getIfAvailable();
        if (properties.enabled() && available == null) {
            // fail at startup, not on the first customer: the AI is on but no chat model was created (check DEEPSEEK_API_KEY)
            throw new IllegalStateException("app.ai.enabled is true but there is no chat model. Check spring.ai.model.chat=deepseek and DEEPSEEK_API_KEY.");
        }
        this.chat = available == null ? null : available.build();
        this.timeout = properties.timeout();
    }

    /** False when no chat model is configured. */
    public boolean available() {
        return chat != null;
    }

    /** Asks the model. Empty when it is not configured, took too long, or failed: the caller falls back to its rules. */
    public Optional<AssistantAnswer> ask(AssistantRequest request) {
        if (chat == null) {
            return Optional.empty();
        }
        Future<AssistantAnswer> pending = executor.submit(() -> call(request));
        try {
            return Optional.ofNullable(pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            pending.cancel(true);
            log.warn("The AI model did not answer within {}", timeout);
        } catch (ExecutionException e) {
            // log the type and message only, never the prompt or the customer's text
            log.warn("The AI call failed: {}", e.getCause().toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return Optional.empty();
    }

    private AssistantAnswer call(AssistantRequest request) {
        List<Message> history = request.history().stream()
                .<Message>map(line -> line.fromCustomer() ? new UserMessage(line.text()) : new AssistantMessage(line.text()))
                .toList();
        ChatResponse response = chat.prompt()
                .system(request.system())
                .messages(history)
                .user(request.userText())
                .tools(request.tools().toArray())
                .call()
                .chatResponse();
        if (response == null) {
            return null;
        }
        String text = response.getResult() == null || response.getResult().getOutput() == null ? "" : response.getResult().getOutput().getText();
        var usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
        int in = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        int out = usage == null || usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        return new AssistantAnswer(text == null ? "" : text, in, out);
    }
}
