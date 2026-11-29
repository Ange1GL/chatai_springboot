package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class WebhookSignaturesTest {

    static final byte[] BODY = "{\"object\":\"whatsapp_business_account\"}".getBytes(StandardCharsets.UTF_8);
    static final String SECRET = "app-secret-for-the-tests";

    @Test
    void theSignatureIsTheHmacSha256OfTheRawBody() {
        // known value, computed independently: HMAC-SHA256("The quick brown fox...", key "key")
        assertThat(WebhookSignatures.compute("The quick brown fox jumps over the lazy dog".getBytes(StandardCharsets.UTF_8), "key"))
                .isEqualTo("sha256=f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
    }

    @Test
    void acceptsTheRightSignatureOnly() {
        String signature = WebhookSignatures.compute(BODY, SECRET);
        assertThat(WebhookSignatures.isValid(BODY, signature, SECRET)).isTrue();
        assertThat(WebhookSignatures.isValid(BODY, signature, "another-secret")).isFalse();
        assertThat(WebhookSignatures.isValid("{}".getBytes(StandardCharsets.UTF_8), signature, SECRET)).isFalse();   // body changed
        assertThat(WebhookSignatures.isValid(BODY, signature.toUpperCase(), SECRET)).isFalse();
        assertThat(WebhookSignatures.isValid(BODY, signature.substring(7), SECRET)).isFalse();                       // without "sha256="
        assertThat(WebhookSignatures.isValid(BODY, "sha256=", SECRET)).isFalse();
        assertThat(WebhookSignatures.isValid(BODY, "", SECRET)).isFalse();
        assertThat(WebhookSignatures.isValid(BODY, null, SECRET)).isFalse();
    }

    @Test
    void theRawBytesMatterNotTheirMeaning() {
        byte[] spaced = "{ \"object\": \"whatsapp_business_account\" }".getBytes(StandardCharsets.UTF_8); // same JSON, other bytes
        assertThat(WebhookSignatures.isValid(spaced, WebhookSignatures.compute(BODY, SECRET), SECRET)).isFalse();
    }

    @Test
    void comparesSecretsInConstantTimeAndOnlyEqualOnesMatch() {
        assertThat(WebhookSignatures.safeEquals("verify-token-1234567", "verify-token-1234567")).isTrue();
        assertThat(WebhookSignatures.safeEquals("verify-token-1234567", "verify-token-1234568")).isFalse();
        assertThat(WebhookSignatures.safeEquals("short", "a-much-longer-value")).isFalse();
        assertThat(WebhookSignatures.safeEquals("", "x")).isFalse();
    }
}
