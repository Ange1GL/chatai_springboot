package github.angellarios.chatbotai.service.conversation;

import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based understanding of short Spanish messages (Mexican usage). Pure functions, no I/O. It covers the common ways
 * to say a service, a day, a time or yes/no, so the happy path never needs the AI (RN-13). Anything it cannot read comes
 * back empty; the conversation then re-asks and, after two misses, shows the fixed menu (RN-12).
 */
public final class Interpreter {

    private Interpreter() {
    }

    /** Lowercase, no accents, simple punctuation turned into spaces ("¿Mañana?" becomes "manana"). */
    public static String normalize(String text) {
        return Normalizer.normalize(text.toLowerCase(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^a-z0-9:/.\\-\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static boolean find(String regex, String text) {
        return Pattern.compile(regex).matcher(text).find();
    }

    // ---------------------------------------------------------------- services

    private static final Map<String, List<String>> SERVICE_WORDS = new LinkedHashMap<>();

    static {
        SERVICE_WORDS.put("HAIRCUT", List.of("corte", "pelo", "cabello", "rapad", "fade", "degradado"));
        SERVICE_WORDS.put("BEARD", List.of("barba", "rasur", "afeit", "perfilad"));
        SERVICE_WORDS.put("COMBO", List.of("combo", "paquete", "completo", "las dos", "ambos"));
    }

    /** The service code the text asks for, or empty when it is unclear. "Corte y barba" is the combo. */
    public static Optional<String> matchService(String text, List<CatalogItemResponse> services) {
        String n = normalize(text);
        if (n.isEmpty()) {
            return Optional.empty();
        }
        Set<String> available = new LinkedHashSet<>();
        services.forEach(s -> available.add(s.code()));

        // naming the service in full is the clearest signal and beats keyword guesses
        List<CatalogItemResponse> byName = services.stream().filter(s -> {
            String name = normalize(s.name());
            return name.length() >= 4 && n.contains(name);
        }).toList();
        if (byName.size() == 1) {
            return Optional.of(byName.getFirst().code());
        }

        Set<String> hits = new LinkedHashSet<>();
        SERVICE_WORDS.forEach((code, words) -> {
            if (available.contains(code) && words.stream().anyMatch(n::contains)) {
                hits.add(code);
            }
        });
        if (hits.contains("HAIRCUT") && hits.contains("BEARD") && available.contains("COMBO")) {
            return Optional.of("COMBO");
        }
        return hits.size() == 1 ? Optional.of(hits.iterator().next()) : Optional.empty();
    }

    // ---------------------------------------------------------------- days

    private static final String[] WEEKDAY_NAMES = {"domingo", "lunes", "martes", "miercoles", "jueves", "viernes", "sabado"}; // 0 = Sunday
    private static final String[] MONTH_NAMES = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"};
    private static final Pattern ISO_DATE = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    private static final Pattern NAMED_DATE = Pattern.compile("\\b(\\d{1,2})\\s*(?:de\\s+)?(" + String.join("|", MONTH_NAMES) + ")(?:\\s+(?:de\\s+)?(\\d{4}))?\\b");
    private static final Pattern NUMERIC_DATE = Pattern.compile("\\b(\\d{1,2})[/-](\\d{1,2})(?:[/-](\\d{2,4}))?\\b");
    private static final Pattern DAY_OF_MONTH = Pattern.compile("\\bel (\\d{1,2})\\b");

    private static Optional<LocalDate> asDate(int year, int month, int day) {
        try {
            return Optional.of(LocalDate.of(year, month, day));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    /** A day and month with no year means the next time it happens (this year, else next). */
    private static Optional<LocalDate> nextOccurrence(int month, int day, LocalDate today) {
        Optional<LocalDate> thisYear = asDate(today.getYear(), month, day);
        if (thisYear.isPresent() && !thisYear.get().isBefore(today)) {
            return thisYear;
        }
        return asDate(today.getYear() + 1, month, day);
    }

    /**
     * The day the text names, or empty. {@code today} is the shop's local date. Understands: hoy, mañana, pasado mañana,
     * a weekday name (the next one), "15 de diciembre", "15/12", "15/12/2026", "2026-12-15" and "el 15".
     */
    public static Optional<LocalDate> parseDay(String text, LocalDate today) {
        // "en la mañana" means morning, not tomorrow
        String n = normalize(text).replaceAll("\\b(en|por|de|a) la manana\\b", " ").replaceAll("\\s+", " ");

        if (find("\\bpasado manana\\b", n)) return Optional.of(today.plusDays(2));
        if (find("\\bhoy\\b", n)) return Optional.of(today);
        if (find("\\bmanana\\b", n)) return Optional.of(today.plusDays(1));

        for (int weekday = 0; weekday < WEEKDAY_NAMES.length; weekday++) {
            if (find("\\b" + WEEKDAY_NAMES[weekday] + "\\b", n)) {
                int todayIndex = Formats.weekdayOf(today);
                int ahead = (weekday - todayIndex + 7) % 7;
                return Optional.of(today.plusDays(ahead == 0 ? 7 : ahead)); // strictly after today
            }
        }

        Matcher iso = ISO_DATE.matcher(n);
        if (iso.find()) {
            return asDate(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)), Integer.parseInt(iso.group(3)));
        }

        Matcher named = NAMED_DATE.matcher(n);
        if (named.find()) {
            int month = List.of(MONTH_NAMES).indexOf(named.group(2)) + 1;
            int day = Integer.parseInt(named.group(1));
            return named.group(3) != null ? asDate(Integer.parseInt(named.group(3)), month, day) : nextOccurrence(month, day, today);
        }

        Matcher numeric = NUMERIC_DATE.matcher(n);
        if (numeric.find()) {
            int day = Integer.parseInt(numeric.group(1));
            int month = Integer.parseInt(numeric.group(2));
            if (numeric.group(3) != null) {
                int year = Integer.parseInt(numeric.group(3));
                return asDate(year < 100 ? 2000 + year : year, month, day);
            }
            return nextOccurrence(month, day, today);
        }

        Matcher dayOfMonth = DAY_OF_MONTH.matcher(n);
        if (dayOfMonth.find()) {
            int day = Integer.parseInt(dayOfMonth.group(1));
            Optional<LocalDate> thisMonth = asDate(today.getYear(), today.getMonthValue(), day);
            if (thisMonth.isPresent() && !thisMonth.get().isBefore(today)) {
                return thisMonth;
            }
            return today.getMonthValue() == 12 ? asDate(today.getYear() + 1, 1, day) : asDate(today.getYear(), today.getMonthValue() + 1, day);
        }
        return Optional.empty();
    }

    // ---------------------------------------------------------------- times

    private static final Pattern WITH_MINUTES = Pattern.compile("\\b(\\d{1,2})[:.](\\d{2})\\s*(am|pm)?\\b");
    private static final Pattern WITH_MERIDIEM = Pattern.compile("\\b(\\d{1,2})\\s*(am|pm)\\b");
    private static final Pattern AT_HOUR = Pattern.compile("\\ba las (\\d{1,2})(?:\\s+y\\s+(media|cuarto))?\\b");
    /** "9 de la mañana" and "4 de la tarde / noche": the part of the day written as words becomes am / pm. */
    private static final Pattern SPOKEN_MORNING = Pattern.compile("\\b(\\d{1,2}(?:[:.]\\d{2})?)\\s*(?:de|en|por) la (?:manana|madrugada)\\b");
    private static final Pattern SPOKEN_AFTERNOON = Pattern.compile("\\b(\\d{1,2}(?:[:.]\\d{2})?)\\s*(?:de|en|por) la (?:tarde|noche)\\b");
    private static final Pattern MORNING_WORDS = Pattern.compile("\\b(?:(?:en|por|de|a) la (?:manana|madrugada)|temprano|temprana|tempranito)\\b");
    private static final Pattern AFTERNOON_WORDS = Pattern.compile("\\b(?:(?:en|por|de|a) la (?:tarde|noche)|tarde|noche|tardecito|al final del dia)\\b");
    private static final Pattern BARE_HOUR = Pattern.compile("^(\\d{1,2})(?:\\s*(?:hrs?|horas?))?$");

    public static Optional<Integer> parseTime(String text) {
        return parseTime(text, false);
    }

    /**
     * A time of day as minutes after midnight, or empty. Understands "10", "10:30", "4 pm", "4:30pm", "a las 4",
     * "a las 4 y media", "16:00". Without am/pm an hour from 1 to 8 is read as the afternoon (a barbershop is not open
     * at 4 am). {@code bare} also accepts a lone number such as "4".
     */
    public static Optional<Integer> parseTime(String text, boolean bare) {
        String n = normalize(text).replaceAll("\\ba\\s*\\.?\\s*m\\.?(?=\\s|$)", "am").replaceAll("\\bp\\s*\\.?\\s*m\\.?(?=\\s|$)", "pm");
        n = SPOKEN_MORNING.matcher(n).replaceAll("$1 am");
        n = SPOKEN_AFTERNOON.matcher(n).replaceAll("$1 pm");

        Matcher withMinutes = WITH_MINUTES.matcher(n);
        if (withMinutes.find()) {
            return toMinutes(Integer.parseInt(withMinutes.group(1)), Integer.parseInt(withMinutes.group(2)), withMinutes.group(3));
        }
        Matcher withMeridiem = WITH_MERIDIEM.matcher(n);
        if (withMeridiem.find()) {
            return toMinutes(Integer.parseInt(withMeridiem.group(1)), 0, withMeridiem.group(2));
        }
        Matcher atHour = AT_HOUR.matcher(n);
        if (atHour.find()) {
            int extra = "media".equals(atHour.group(2)) ? 30 : "cuarto".equals(atHour.group(2)) ? 15 : 0;
            return toMinutes(Integer.parseInt(atHour.group(1)), extra, null);
        }
        if (bare) {
            Matcher lone = BARE_HOUR.matcher(n);
            if (lone.find()) {
                return toMinutes(Integer.parseInt(lone.group(1)), 0, null);
            }
        }
        return Optional.empty();
    }

    /**
     * A part of the day named in words, or empty: "en la mañana" and "temprano" are the morning; "en la tarde", "en la
     * noche" and "más tarde" are the afternoon. Only meaningful when the text has no clock time (see {@link #parseTime}).
     */
    public static Optional<DayPart> parseDayPart(String text) {
        String n = normalize(text);
        if (MORNING_WORDS.matcher(n).find()) return Optional.of(DayPart.MORNING);
        if (AFTERNOON_WORDS.matcher(n).find()) return Optional.of(DayPart.AFTERNOON);
        return Optional.empty();
    }

    private static Optional<Integer> toMinutes(int hour, int minute, String meridiem) {
        if (minute > 59 || hour > 23) {
            return Optional.empty();
        }
        int h = hour;
        if ("pm".equals(meridiem) && h < 12) {
            h += 12;
        } else if ("am".equals(meridiem) && h == 12) {
            h = 0;
        } else if (meridiem == null && h >= 1 && h <= 8) {
            h += 12;
        }
        return Optional.of(h * 60 + minute);
    }

    // ---------------------------------------------------------------- yes / no / change

    public static boolean isYes(String text) {
        return find("^(si|sip|sii+|claro|ok|okay|oki|dale|va|vale|listo|confirmo|confirmar|confirmado|de acuerdo|simon|por supuesto|correcto|afirmativo)\\b", normalize(text));
    }

    /**
     * A clear "yes, book it" in natural words ("perfecto, agéndala", "confírmala por favor"). Stricter than it looks: any
     * hedge, negation, question or change of plan ("no", "mejor", "cambiar", "tal vez", "?") makes it false, because only an
     * explicit confirmation may confirm an appointment (RN-09). This decides, not the AI: the model can never confirm.
     */
    public static boolean isExplicitConfirmation(String text) {
        String n = normalize(text);
        // commands and first person only ("confirmo", "confírmala", "agéndala"), never statements about the past ("ya confirmaste")
        boolean affirms = find("\\b(confirm(o|a|ar|ala|alo|ame|amela|amelo)|agend(a|ar|ala|alo|ame|amela|amelo)|apart(a|ar|ala|alo|ame)|si|dale|listo|ok|okay|va|vale|perfecto|adelante|de acuerdo|correcto|esta bien)\\b", n);
        return affirms && !hedges(text);
    }

    /**
     * Decides whether a message at the confirmation step books the appointment: a yes (prefix "sí", "ok"...) or an explicit
     * confirmation, and no hedge. "sí pero mejor a las 5" starts with a yes but changes the plan, so it must not book (RN-09).
     */
    public static boolean confirms(String text) {
        return (isYes(text) || isExplicitConfirmation(text)) && !hedges(text);
    }

    private static boolean hedges(String text) {
        String n = normalize(text);
        return text.contains("?") || text.contains("¿")
                || find("\\b(no|nunca|cancel\\w*|cambi\\w*|mejor|otra|otro|otras|otros|despues|luego|pero|quiza\\w*|tal vez|talvez|dudo|segur[oa]|sistema|instruccion\\w*|ignora\\w*|dice|prompt)\\b", n);
    }

    public static boolean isNo(String text) {
        String n = normalize(text);
        // "no sé", "no estoy seguro", "no creo": doubt is not a refusal, so the slot stays held
        if (find("^no\\s+(se|estoy\\s+segur\\w*|creo|lo\\s+se|tengo\\s+claro)\\b", n)) {
            return false;
        }
        return find("^(no|nel|nop|nope|cancelar|cancela|cancelo|nada|ya no|olvidalo)\\b", n);
    }

    /**
     * The customer wants to see, move or cancel an appointment they already have ("mis citas", "reprogramar", "cancelar
     * mi cita"). Used by the "my appointments" flow (a later phase).
     */
    public static boolean wantsMyAppointments(String text) {
        return find("\\b(mis citas|mi cita|ver mi cita|reprogram\\w*|reagend\\w*|(mover|cambiar|modificar|cancelar|cancela|anular|quitar) (mi|la|esa|una) cita|quiero cancelar|cancelar cita)\\b", normalize(text));
    }

    /** At the appointment screen: "reprogramar", "moverla", "cambiarla", "otra fecha". */
    public static boolean wantsReschedule(String text) {
        return find("\\b(reprogram\\w*|reagend\\w*|mover\\w*|cambi\\w*|modific\\w*|otra (hora|fecha|dia))\\b", normalize(text));
    }

    /** At the appointment screen: any form of "cancel". */
    public static boolean wantsCancel(String text) {
        return find("\\b(cancel\\w*|anul\\w*)\\b", normalize(text));
    }

    public static boolean wantsChange(String text) {
        return find("\\bcambi", normalize(text));
    }

    public static boolean wantsRestart(String text) {
        return find("^(menu|inicio|empezar|reiniciar|volver|de nuevo|otra vez)\\b", normalize(text));
    }

    // ---------------------------------------------------------------- name

    private static final Pattern NAME_INTRO = Pattern.compile("^(hola[, ]+)?(me llamo|mi nombre es|soy|a nombre de)\\s+", Pattern.CASE_INSENSITIVE);

    /** A name the customer typed (RN-08), or empty when it is not one. "Soy Pedro López" gives "Pedro López". */
    public static Optional<String> cleanName(String text) {
        String stripped = NAME_INTRO.matcher(text.trim()).replaceFirst("")
                .replaceAll("\\s+", " ")
                .replaceAll("[.,;:!¡¿?]+$", "")
                .trim();
        if (stripped.length() < 2 || stripped.length() > 60 || !find("\\p{L}", stripped) || find("\\d{3,}", stripped)) {
            return Optional.empty();
        }
        return Optional.of(stripped);
    }
}
