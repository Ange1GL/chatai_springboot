package github.angellarios.chatbotai.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * One way to write a phone number everywhere it is stored or compared (RN-38): E.164 with the "+", for example
 * {@code +527712710797}, so the owner can copy it from the platform and paste it straight into the dialer.
 *
 * <p>WhatsApp sends numbers as digits only, country code first. A Mexican mobile arrives as {@code 521} + 10 digits (the extra
 * {@code 1} is an old mobile marker); it is the same line as {@code 52} + 10 digits, so the 1 is dropped. The admin never gets
 * a country code added for them: {@link #hasCountryCode} says whether they typed it.
 */
public final class PhoneNumbers {

    /** What a keyset cursor over phone numbers looks like: a stored number ("+" optional, older rows have none) or an anonymized one. */
    public static final String CURSOR_REGEX = "^(\\+?\\d{8,15}|deleted-\\d+)$";

    private static final int MIN_DIGITS = 8;
    private static final int MAX_DIGITS = 15; // E.164 allows at most 15 digits
    private static final Pattern MEXICAN_MOBILE_WITH_MARKER = Pattern.compile("^521(\\d{10})$");
    private static final Pattern MEXICAN_LINE = Pattern.compile("^52\\d{10}$");
    private static final String PLUS = "+";

    private PhoneNumbers() {
    }

    /** "+" and the digits, the Mexican mobile marker dropped. Empty when it cannot be a phone (8 to 15 digits). */
    public static Optional<String> canonical(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String digits = input.replaceAll("\\D", "");
        if (digits.length() < MIN_DIGITS || digits.length() > MAX_DIGITS) {
            return Optional.empty();
        }
        return Optional.of(PLUS + MEXICAN_MOBILE_WITH_MARKER.matcher(digits).replaceFirst("52$1"));
    }

    /** True when what the admin typed starts with "+": the country code is theirs to write, it is never guessed. */
    public static boolean hasCountryCode(String input) {
        return input != null && input.trim().startsWith(PLUS);
    }

    /** Every form under which the same line may have been stored (used to find an existing customer). */
    public static List<String> variants(String canonical) {
        List<String> forms = new ArrayList<>();
        forms.add(canonical);
        String digits = canonical.startsWith(PLUS) ? canonical.substring(1) : canonical;
        forms.add(digits);
        if (MEXICAN_LINE.matcher(digits).matches()) {
            forms.add("521" + digits.substring(2));
        }
        return forms.stream().distinct().toList();
    }

    /** For logs: never print a whole phone number. */
    public static String mask(String phone) {
        if (phone == null || phone.isEmpty()) {
            return "***";
        }
        return "***" + phone.substring(Math.max(0, phone.length() - 4));
    }

    /** For logs: how a number is written (the first three characters, which are the country code, and the length), never the number. */
    public static String shape(String phone) {
        if (phone == null || phone.isEmpty()) {
            return "empty";
        }
        return phone.substring(0, Math.min(3, phone.length())) + "..(" + phone.length() + " chars)";
    }
}
