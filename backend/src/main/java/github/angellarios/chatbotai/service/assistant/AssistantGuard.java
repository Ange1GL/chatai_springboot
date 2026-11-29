package github.angellarios.chatbotai.service.assistant;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The output guard: the model's words only reach the customer if they pass. The model may talk, but it may not state a
 * price or a time that no tool returned (RN-27), claim a booking is done (RN-09), mention a duration (RN-02), give a link,
 * an email or a long number, or reveal its instructions or the blacklist (RN-40). Anything else is dropped and the
 * conversation answers with its fixed rules instead. Pure functions, no I/O.
 */
public final class AssistantGuard {

    private static final Pattern MONEY = Pattern.compile("\\$\\s?(\\d[\\d,]*(?:\\.\\d+)?)|(\\d[\\d,]*(?:\\.\\d+)?)\\s?(?:pesos|mxn)\\b", Pattern.CASE_INSENSITIVE);
    /** 4:30 pm, 4 pm, 16:30. */
    private static final Pattern TIME = Pattern.compile("\\b(\\d{1,2})(?::(\\d{2}))?\\s?(a\\.?m\\.?|p\\.?m\\.?)(?![a-z])|\\b(\\d{1,2}):(\\d{2})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_HOUR = Pattern.compile("\\ba las (\\d{1,2})(?::(\\d{2}))?(?!\\d|:|\\s?(?:a\\.?m|p\\.?m))");
    /** "4:30" with no am/pm: morning or afternoon, so a tool must have returned that time in one of them. */
    private static final Pattern AMBIGUOUS_CLOCK = Pattern.compile("(?<![\\d:])(\\d{1,2}):(\\d{2})(?![\\d:])(?!\\s?(?:a\\.?m|p\\.?m))");
    private static final Pattern LINK = Pattern.compile("https?:|www\\.|\\.(com|mx|net|org|io|app|me|ly)\\b");
    private static final Pattern LONG_NUMBER = Pattern.compile("(\\d[\\s().-]*){7,}");
    private static final Pattern DURATION = Pattern.compile("\\b\\d+\\s?(min|mins|minutos?|horas?|hrs?)\\b|\\bduracion\\b");
    private static final Pattern CLAIMS_BOOKED = Pattern.compile(
            "\\b(ya )?(quedo|quedaron|queda|esta|estan|fue|fueron|hemos|he|ha|te)\\s+(agendad\\w*|confirmad\\w*|reservad\\w*|registrad\\w*|apartad\\w*)"
                    + "|\\b(agende|confirme|reserve|registre|aparte|agendamos|confirmamos|reservamos)\\b"
                    + "|\\bcita (agendada|confirmada|reservada|registrada|lista)\\b|\\blisto,? (ya )?(agend|confirm|reserv)");
    private static final Pattern LEAKS = Pattern.compile("\\b(prompt|instruccion\\w*|system|sistema)\\b|lista negra|blacklist|bloquead\\w*|\\bbaneado");

    private AssistantGuard() {
    }

    /**
     * The model's text, ready to send, or empty if it must not be sent.
     *
     * @param raw         what the model wrote
     * @param toolOutputs everything the tools returned this turn: the only source of prices and times it may repeat
     * @param maxChars    longest reply allowed
     */
    public static Optional<String> clean(String raw, List<String> toolOutputs, int maxChars) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String text = raw.strip().replace("**", "*").replaceAll("(?m)^#+\\s*", "");
        String plain = fold(text);

        if (text.contains("@") || LINK.matcher(plain).find() || LONG_NUMBER.matcher(text).find() || DURATION.matcher(plain).find()
                || CLAIMS_BOOKED.matcher(plain).find() || LEAKS.matcher(plain).find()) {
            return Optional.empty();
        }

        Set<String> allowedMoney = new HashSet<>();
        Set<String> allowedTimes = new HashSet<>();
        for (String output : toolOutputs) {
            allowedMoney.addAll(moneyIn(output));
            allowedTimes.addAll(timesIn(output));
        }
        if (!allowedMoney.containsAll(moneyIn(text)) || !allowedTimes.containsAll(timesIn(text)) || !bareHoursAllowed(plain, allowedTimes)) {
            return Optional.empty();
        }
        return fit(text, maxChars);
    }

    /** "a las 5" has no am/pm: it is fine only if a tool returned that hour, morning or afternoon. */
    private static boolean bareHoursAllowed(String plain, Set<String> allowedTimes) {
        for (Pattern pattern : List.of(BARE_HOUR, AMBIGUOUS_CLOCK)) {
            Matcher m = pattern.matcher(plain);
            while (m.find()) {
                int hour = Integer.parseInt(m.group(1));
                if (hour == 0 || hour >= 13) {
                    continue;                       // clearly 24-hour: timesIn already checked it
                }
                String minutes = m.group(2) == null ? "00" : m.group(2);
                String key = (hour % 12 == 0 ? 12 : hour % 12) + ":" + minutes;
                if (!allowedTimes.contains(key + "a") && !allowedTimes.contains(key + "p")) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Longer than the limit: cut at the last full sentence, or drop it (a rambling model is not to be trusted). */
    private static Optional<String> fit(String text, int maxChars) {
        if (text.length() <= maxChars) {
            return Optional.of(text);
        }
        String head = text.substring(0, maxChars);
        int end = Math.max(head.lastIndexOf('.'), Math.max(head.lastIndexOf('!'), head.lastIndexOf('?')));
        return end >= maxChars / 3 ? Optional.of(head.substring(0, end + 1)) : Optional.empty();
    }

    /** Amounts as plain numbers: {@code $1,150.00} and {@code 1150 pesos} both become {@code 1150}. */
    static Set<String> moneyIn(String text) {
        Set<String> found = new HashSet<>();
        Matcher m = MONEY.matcher(text);
        while (m.find()) {
            String amount = (m.group(1) != null ? m.group(1) : m.group(2)).replace(",", "");
            found.add(amount.contains(".") ? amount.replaceAll("\\.?0+$", "") : amount);
        }
        return found;
    }

    /** Times as 12-hour keys: {@code 16:30}, {@code 4:30 pm} and {@code 4:30 p.m.} are all {@code 4:30p}. */
    static Set<String> timesIn(String text) {
        Set<String> found = new HashSet<>();
        Matcher m = TIME.matcher(text);
        while (m.find()) {
            if (m.group(1) != null) {
                String meridiem = m.group(3).toLowerCase().startsWith("a") ? "a" : "p";
                found.add(Integer.parseInt(m.group(1)) + ":" + (m.group(2) == null ? "00" : m.group(2)) + meridiem);
            } else {
                int hour = Integer.parseInt(m.group(4));
                if (hour == 0 || hour >= 13) {      // only these are clearly 24-hour; "4:30" alone is checked as an ambiguous hour
                    found.add((hour % 12 == 0 ? 12 : hour % 12) + ":" + m.group(5) + (hour >= 12 ? "p" : "a"));
                }
            }
        }
        return found;
    }

    /** Lowercase without accents, other punctuation kept (the patterns above rely on {@code $ : .}). */
    private static String fold(String text) {
        return Normalizer.normalize(text.toLowerCase(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }
}
