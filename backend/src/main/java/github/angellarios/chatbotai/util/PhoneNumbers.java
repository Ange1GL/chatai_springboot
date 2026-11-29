package github.angellarios.chatbotai.util;

import java.util.List;
import java.util.Optional;

/**
 * WhatsApp numbers arrive as digits only (country code first, no "+"), but an admin may type
 * "+52 (55) 1234-5678". Everything that stores or compares a number goes through here, so the same line is
 * always the same key (RN-38).
 *
 * <p>Mexico quirk: a mobile can show up as {@code 52} + 10 digits or {@code 521} + 10 digits (the extra
 * {@code 1} is an old mobile marker). It is the same line, so the canonical form drops the {@code 1}.
 */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    /** Digits only, Mexican mobile folded into 52 + 10 digits. Empty when it cannot be a phone (8 to 15 digits). */
    public static Optional<String> canonical(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String digits = input.replaceAll("\\D", "");
        if (digits.length() < 8 || digits.length() > 15) { // E.164 allows at most 15 digits
            return Optional.empty();
        }
        if (digits.startsWith("521") && digits.length() == 13) {
            return Optional.of("52" + digits.substring(3));
        }
        return Optional.of(digits);
    }

    /** Every form under which the same line may be stored (used to find an existing customer). */
    public static List<String> variants(String canonical) {
        if (canonical.startsWith("52") && canonical.length() == 12) {
            return List.of(canonical, "521" + canonical.substring(2));
        }
        return List.of(canonical);
    }

    /** For logs: never print a whole phone number. */
    public static String mask(String phone) {
        if (phone == null || phone.isEmpty()) {
            return "***";
        }
        return "***" + phone.substring(Math.max(0, phone.length() - 4));
    }
}
