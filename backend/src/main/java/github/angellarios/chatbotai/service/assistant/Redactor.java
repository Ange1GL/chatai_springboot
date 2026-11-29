package github.angellarios.chatbotai.service.assistant;

import java.util.regex.Pattern;

/**
 * Removes personal data from what is sent to the model (the model does not need it): the customer's name, phone-like
 * numbers, emails and links. Pure function.
 */
public final class Redactor {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern LINK = Pattern.compile("(?i)(https?://|www\\.)\\S+");
    private static final Pattern LONG_NUMBER = Pattern.compile("\\+?(\\d[\\s().-]*){7,}");

    private Redactor() {
    }

    public static String redact(String text, String customerName) {
        if (text == null) {
            return "";
        }
        String out = EMAIL.matcher(text).replaceAll("[correo]");
        out = LINK.matcher(out).replaceAll("[enlace]");
        out = LONG_NUMBER.matcher(out).replaceAll("[número]");
        if (customerName != null) {
            for (String part : customerName.trim().split("\\s+")) {
                if (part.length() >= 2) {
                    out = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(part) + "(?![\\p{L}\\p{N}])").matcher(out).replaceAll("[cliente]");
                }
            }
        }
        return out;
    }

    /** The customer's text cut to {@code max} characters. */
    public static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
