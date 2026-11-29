package github.angellarios.chatbotai.service.conversation;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

/** Text and date helpers for the messages. Spanish names are fixed here (not the system locale) so the text is the same everywhere. */
public final class Formats {

    private static final String[] WEEKDAYS = {"domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado"};
    private static final String[] MONTHS = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"};

    private Formats() {
    }

    /** The calendar day and the minute of day an instant falls on in the shop time zone. */
    public record LocalParts(LocalDate date, int minutes) {
    }

    /** {@code $150.00} for MXN, {@code USD 150.00} otherwise. Prices are integer cents (RN-03): no floating point. */
    public static String formatPrice(int cents, String currency) {
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        String amount = format.format(BigDecimal.valueOf(cents, 2));
        return "MXN".equals(currency) ? "$" + amount : currency + " " + amount;
    }

    /** Shortens to WhatsApp's field limits (list rows 24, buttons 20) instead of failing the send. */
    public static String fit(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1).stripTrailing() + "…";
    }

    /** 0 = Sunday .. 6 = Saturday. */
    public static int weekdayOf(LocalDate date) {
        return date.getDayOfWeek().getValue() % 7;
    }

    /** "Martes 1 de diciembre" */
    public static String formatDayLong(LocalDate date) {
        return capitalize(WEEKDAYS[weekdayOf(date)]) + " " + date.getDayOfMonth() + " de " + MONTHS[date.getMonthValue() - 1];
    }

    /** For list rows: "Hoy", "Mañana" or "Mar 1 dic" (24 characters at most). */
    public static String formatDayShort(LocalDate date, LocalDate today) {
        if (date.equals(today)) {
            return "Hoy";
        }
        if (date.equals(today.plusDays(1))) {
            return "Mañana";
        }
        return capitalize(WEEKDAYS[weekdayOf(date)].substring(0, 3)) + " " + date.getDayOfMonth() + " " + MONTHS[date.getMonthValue() - 1].substring(0, 3);
    }

    /** Minutes after midnight to "10:00 am" / "4:30 pm". */
    public static String formatTime12(int minutes) {
        int hours = minutes / 60;
        int hour12 = hours % 12 == 0 ? 12 : hours % 12;
        return hour12 + ":" + String.format("%02d", minutes % 60) + (hours < 12 ? " am" : " pm");
    }

    public static LocalParts localParts(Instant instant, ZoneId zone) {
        ZonedDateTime local = instant.atZone(zone);
        return new LocalParts(local.toLocalDate(), local.getHour() * 60 + local.getMinute());
    }

    /** The instant of a local wall-clock time (a date plus minutes after midnight) in the shop time zone. */
    public static Instant instantAt(LocalDate date, int minutes, ZoneId zone) {
        return date.atTime(minutes / 60, minutes % 60).atZone(zone).toInstant();
    }

    public static LocalDate todayIn(ZoneId zone, Instant now) {
        return now.atZone(zone).toLocalDate();
    }

    private static String capitalize(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
