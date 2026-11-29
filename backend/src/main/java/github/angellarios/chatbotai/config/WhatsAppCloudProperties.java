package github.angellarios.chatbotai.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Sending messages through Meta's Cloud API ({@code whatsapp.cloud.*} in {@code application.yaml}). Mapped with
 * {@code @ConfigurationProperties}, like the reference project's {@code WhatsAppCloudProperties}. Without the token or the number
 * the app starts, but replies fail with {@code WhatsAppNotConfiguredException}.
 *
 * @param systemUserToken permanent token of Meta's system user; a secret, never logged ({@code SYSTEM_USER_EMPLOYEE_META})
 * @param phoneNumberId   id of the sending number ({@code WHATSAPP_PHONE_NUMBER_ID}); also makes the webhook ignore messages meant for
 *                        another number of the same Meta app
 * @param apiVersion      Graph API version, in the URL ({@code application.yaml}: check Meta's docs when it changes)
 * @param baseUrl         Meta's Graph API address
 * @param connectTimeout  how long to wait to connect to Meta
 * @param readTimeout     how long to wait for Meta's answer
 */
@Validated
@ConfigurationProperties(prefix = "whatsapp.cloud")
public record WhatsAppCloudProperties(
        @DefaultValue("") String systemUserToken,
        @DefaultValue("") String phoneNumberId,
        @NotBlank @Pattern(regexp = "^v\\d+\\.\\d+$") @DefaultValue("v26.0") String apiVersion,
        @NotBlank @DefaultValue("https://graph.facebook.com") String baseUrl,
        @NotNull @DefaultValue("5s") Duration connectTimeout,
        @NotNull @DefaultValue("10s") Duration readTimeout) {

    /** Replies can only be sent when both the token and the number are set. */
    public boolean senderEnabled() {
        return systemUserToken != null && !systemUserToken.isBlank() && phoneNumberId != null && !phoneNumberId.isBlank();
    }

    @Override
    public String toString() {
        return "WhatsAppCloudProperties[systemUserToken=***, phoneNumberId=" + phoneNumberId + ", apiVersion=" + apiVersion + ", baseUrl=" + baseUrl + "]";
    }
}
