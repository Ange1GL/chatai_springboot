package github.angellarios.chatbotai.client.ai;

import static org.assertj.core.api.Assertions.assertThat;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * The DeepSeek model is wired from application.yaml without calling it: a made-up key (from the test profile) and model name are enough to
 * build the beans. Nothing here reaches the network. In every other test the AI is switched off (app.ai.enabled=false), so the bean exists
 * but is never used.
 */
@TestPropertySource(properties = {
        "app.ai.enabled=true",
        "DEEPSEEK_MODEL=test-model-name"})
class DeepSeekProfileWiringTest extends ApiTestSupport {

    @Autowired
    AssistantClient client;
    @Autowired
    AiProperties properties;
    @Autowired
    ChatModel chatModel;

    @Test
    void deepSeekIsTheFixedProviderAndTheSwitchTurnsTheAssistantOn() {
        assertThat(properties.enabled()).isTrue();
        assertThat(properties.model()).isEqualTo("test-model-name");
        assertThat(client.available()).isTrue();
        assertThat(chatModel.getClass().getSimpleName()).contains("DeepSeek");
    }
}
