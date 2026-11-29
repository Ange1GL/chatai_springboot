package github.angellarios.chatbotai.security;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Meta signs every webhook POST: {@code X-Hub-Signature-256: sha256=<hex>}, the HMAC-SHA256 of the RAW request body
 * keyed with the app secret. The raw bytes matter: re-serializing parsed JSON changes them. Comparisons are
 * constant time.
 */
public final class WebhookSignatures {

    private WebhookSignatures() {
    }

    public static String compute(byte[] rawBody, String appSecret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(rawBody));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 is always available", e);
        }
    }

    public static boolean isValid(byte[] rawBody, String header, String appSecret) {
        if (header == null || header.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(compute(rawBody, appSecret).getBytes(StandardCharsets.UTF_8), header.getBytes(StandardCharsets.UTF_8));
    }

    /** Constant-time string comparison for secrets such as the handshake verify token. */
    public static boolean safeEquals(String a, String b) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            // hashing first gives both sides the same length, so the comparison time does not depend on the value
            return MessageDigest.isEqual(sha.digest(a.getBytes(StandardCharsets.UTF_8)), sha.digest(b.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
