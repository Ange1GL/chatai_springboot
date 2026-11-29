package github.angellarios.chatbotai.service.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class FormatsTest {

    static final ZoneId MX = ZoneId.of("America/Mexico_City");

    @Test
    void formatsPricesFromIntegerCents() {
        assertThat(Formats.formatPrice(15_000, "MXN")).isEqualTo("$150.00");
        assertThat(Formats.formatPrice(1_234_567, "MXN")).isEqualTo("$12,345.67");
        assertThat(Formats.formatPrice(5, "MXN")).isEqualTo("$0.05");
        assertThat(Formats.formatPrice(15_000, "USD")).isEqualTo("USD 150.00");
        assertThat(Formats.formatPrice(0, "MXN")).isEqualTo("$0.00");
        assertThat(Formats.formatPrice(10_000_000, "MXN")).isEqualTo("$100,000.00");
    }

    @Test
    void fitShortensToWhatsAppLimitsWithAnEllipsisAndLeavesShortTextAlone() {
        assertThat(Formats.fit("Corte de cabello", 24)).isEqualTo("Corte de cabello");
        assertThat(Formats.fit("Un nombre de servicio demasiado largo", 24)).hasSize(24).endsWith("…");
        assertThat(Formats.fit("x".repeat(24), 24)).hasSize(24).doesNotEndWith("…");
    }

    @Test
    void writesDatesInSpanishWhateverTheSystemLocale() {
        assertThat(Formats.formatDayLong(LocalDate.parse("2026-12-01"))).isEqualTo("Martes 1 de diciembre");
        assertThat(Formats.formatDayLong(LocalDate.parse("2026-12-02"))).isEqualTo("Miércoles 2 de diciembre");
        assertThat(Formats.formatDayLong(LocalDate.parse("2027-01-09"))).isEqualTo("Sábado 9 de enero");
        assertThat(Formats.formatDayLong(LocalDate.parse("2026-11-29"))).isEqualTo("Domingo 29 de noviembre");
    }

    @Test
    void writesTheShortFormForListRows() {
        LocalDate today = LocalDate.parse("2026-11-27");
        assertThat(Formats.formatDayShort(today, today)).isEqualTo("Hoy");
        assertThat(Formats.formatDayShort(LocalDate.parse("2026-11-28"), today)).isEqualTo("Mañana");
        assertThat(Formats.formatDayShort(LocalDate.parse("2026-12-01"), today)).isEqualTo("Mar 1 dic");
        assertThat(Formats.formatDayShort(LocalDate.parse("2026-12-02"), today)).isEqualTo("Mié 2 dic");
        assertThat(Formats.formatDayShort(LocalDate.parse("2026-12-02"), today).length()).isLessThanOrEqualTo(24);
    }

    @Test
    void weekdaysCountFromSunday() {
        assertThat(Formats.weekdayOf(LocalDate.parse("2026-12-01"))).isEqualTo(2);
        assertThat(Formats.weekdayOf(LocalDate.parse("2026-11-29"))).isEqualTo(0);
        assertThat(Formats.weekdayOf(LocalDate.parse("2026-11-28"))).isEqualTo(6);
    }

    @Test
    void writesTwelveHourTimes() {
        assertThat(Formats.formatTime12(600)).isEqualTo("10:00 am");
        assertThat(Formats.formatTime12(990)).isEqualTo("4:30 pm");
        assertThat(Formats.formatTime12(0)).isEqualTo("12:00 am");
        assertThat(Formats.formatTime12(720)).isEqualTo("12:00 pm");
        assertThat(Formats.formatTime12(19 * 60 + 30)).isEqualTo("7:30 pm");
        assertThat(Formats.formatTime12(605)).isEqualTo("10:05 am");
    }

    @Test
    void readsAnInstantInTheShopTimeZone() {
        Instant instant = Instant.parse("2026-12-01T16:00:00Z");
        assertThat(Formats.localParts(instant, MX)).isEqualTo(new Formats.LocalParts(LocalDate.parse("2026-12-01"), 600));
        assertThat(Formats.todayIn(MX, Instant.parse("2026-12-02T03:00:00Z"))).isEqualTo(LocalDate.parse("2026-12-01")); // still the 1st in Mexico
        assertThat(Formats.todayIn(ZoneId.of("UTC"), Instant.parse("2026-12-02T03:00:00Z"))).isEqualTo(LocalDate.parse("2026-12-02"));
    }

    @Test
    void buildsTheInstantOfALocalWallClockTime() {
        assertThat(Formats.instantAt(LocalDate.parse("2026-12-01"), 600, MX)).isEqualTo(Instant.parse("2026-12-01T16:00:00Z"));
        assertThat(Formats.instantAt(LocalDate.parse("2026-12-01"), 990, MX)).isEqualTo(Instant.parse("2026-12-01T22:30:00Z"));
    }
}
