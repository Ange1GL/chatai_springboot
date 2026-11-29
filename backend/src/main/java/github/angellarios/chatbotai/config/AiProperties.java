package github.angellarios.chatbotai.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code app.ai.*}. The provider is DeepSeek's own platform (Spring AI starter, API key in {@code DEEPSEEK_API_KEY}, required). The only
 * switch is {@code enabled} ({@code APP_AI_ENABLED}): when false the bot answers with its fixed rules and nothing is sent to DeepSeek.
 *
 * @param enabled           whether free text the rules cannot read goes to the model
 * @param model             the model name, only to label the usage rows (RN-33); the model itself is chosen by
 *                          {@code spring.ai.deepseek.chat.options.model} ({@code DEEPSEEK_MODEL})
 * @param timeout           the longest a turn waits for the model; after that the rules answer instead
 * @param historyMessages   how many of the last messages the model receives, besides the state (RN-32)
 * @param maxReplyChars     longer model texts are cut or dropped, so a reply always fits a WhatsApp message
 * @param maxInputChars     the customer's text is cut to this length before it is sent
 * @param dailyTokenBudget  tokens (input + output) per day in the shop's time zone; once spent, the rules answer alone
 */
@Validated
@ConfigurationProperties("app.ai")
public record AiProperties(
        @DefaultValue("true") boolean enabled,
        @NotBlank @DefaultValue("unset") String model,
        @NotNull @DefaultValue("20s") Duration timeout,
        @Min(0) @DefaultValue("6") int historyMessages,
        @Min(40) @DefaultValue("400") int maxReplyChars,
        @Min(20) @DefaultValue("500") int maxInputChars,
        @Min(1) @DefaultValue("200000") long dailyTokenBudget) {
}
