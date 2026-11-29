package github.angellarios.chatbotai.service.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RedactorTest {

    @Test
    void theCustomersNameIsReplacedWhoeverWritesItAndHoweverItIsCased() {
        assertThat(Redactor.redact("Hola Ana, soy ANA López", "Ana López")).isEqualTo("Hola [cliente], soy [cliente] [cliente]");
    }

    @Test
    void aNameInsideAnotherWordIsLeftAlone() {
        assertThat(Redactor.redact("Un corte para mañana", "Ana")).isEqualTo("Un corte para mañana");
        assertThat(Redactor.redact("Banana", "Ana")).isEqualTo("Banana");
    }

    @Test
    void phoneNumbersEmailsAndLinksAreRemoved() {
        String out = Redactor.redact("llámame al +52 55 1234 5678 o 5512345678, ana@example.com, https://x.com/y", null);
        assertThat(out).doesNotContain("1234", "5512345678", "@", "https").contains("[número]", "[correo]", "[enlace]");
    }

    @Test
    void shortNumbersLikeHoursAreKept() {
        assertThat(Redactor.redact("a las 4:30 pm el día 30", "Ana")).isEqualTo("a las 4:30 pm el día 30");
    }

    @Test
    void textIsCutToTheLimit() {
        assertThat(Redactor.cut("abcdef", 4)).isEqualTo("abcd");
        assertThat(Redactor.cut("abc", 4)).isEqualTo("abc");
    }

    @Test
    void nullTextIsEmpty() {
        assertThat(Redactor.redact(null, "Ana")).isEmpty();
    }
}
