package github.angellarios.chatbotai.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The secrets of Meta's webhook ({@code whatsapp.webhook.*} in {@code application.yaml}). Required, no defaults: the app does not start
 * without them. Mapped with {@code @ConfigurationProperties}, like the reference project's {@code WhatsAppProperties}.
 *
 * @param verifyToken the string typed in Meta's panel; Meta sends it in the GET handshake ({@code WHATSAPP_VERIFY_TOKEN})
 * @param appSecret   the Meta app's secret; signs (HMAC-SHA256) the body of every POST ({@code WHATSAPP_APP_SECRET})
 */
@Validated
@ConfigurationProperties(prefix = "whatsapp.webhook")
public record WhatsAppProperties(@NotBlank String verifyToken, @NotBlank String appSecret) {

    @Override
    public String toString() {
        return "WhatsAppProperties[verifyToken=***, appSecret=***]";
    }
}
