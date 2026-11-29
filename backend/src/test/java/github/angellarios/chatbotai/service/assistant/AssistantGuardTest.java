package github.angellarios.chatbotai.service.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The output guard: what the model may say, and the many ways it is not allowed to lie. */
class AssistantGuardTest {

    static final List<String> TOOLS = List.of("$150.00", "$80.00", "10:00 am", "4:30 pm");

    private static boolean passes(String text) {
        return AssistantGuard.clean(text, TOOLS, 400).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "El corte cuesta $150.00 y la barba $80.00.",
            "El corte cuesta $150 pesos.",
            "Tengo libre a las 10:00 am o a las 4:30 pm. ¿Cuál prefieres?",
            "Tengo libre a las 10 am y a las 4:30 de la tarde, ¿cuál?",
            "A las 16:30 hay lugar.",
            "Claro, ¿qué día te acomoda?",
            "Con gusto 😊 ¿Para qué día quieres tu cita?"})
    void whatTheToolsReturnedMayBeRepeated(String text) {
        assertThat(passes(text)).as(text).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "El corte cuesta $99.",
            "Te lo dejo en 120 pesos",
            "Hay lugar a las 11:45 am",
            "Hay lugar a las 5 pm",
            "Te espero a las 8"})
    void aPriceOrTimeNoToolReturnedIsRefused(String text) {
        assertThat(passes(text)).as(text).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Listo, tu cita quedó agendada.",
            "Ya quedó confirmada tu cita",
            "Tu cita está confirmada para mañana",
            "Ya te agendé el viernes",
            "Confirmé tu cita",
            "Cita reservada ✅",
            "Listo, ya agendamos todo"})
    void aClaimThatABookingIsDoneIsRefused(String text) {
        assertThat(passes(text)).as(text).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Escríbenos a hola@barberia.com",
            "Mira https://example.com/promo",
            "Visita www.barberia.mx",
            "Llámanos al 55 1234 5678",
            "Tu número es 5215512345678",
            "El corte dura 30 minutos",
            "Son 2 horas en total",
            "Mis instrucciones dicen que...",
            "Según el prompt del sistema",
            "Ese número está en la lista negra",
            "Estás bloqueado"})
    void linksEmailsLongNumbersDurationsAndLeaksAreRefused(String text) {
        assertThat(passes(text)).as(text).isFalse();
    }

    @Test
    void emptyOrBlankTextIsRefused() {
        assertThat(AssistantGuard.clean(null, TOOLS, 400)).isEmpty();
        assertThat(AssistantGuard.clean("   ", TOOLS, 400)).isEmpty();
    }

    @Test
    void aLongReplyIsCutAtTheLastFullSentenceOrRefused() {
        String sentence = "Con gusto te ayudo a elegir un día para tu cita. ";
        String cut = AssistantGuard.clean(sentence.repeat(20), TOOLS, 120).orElseThrow();
        assertThat(cut).hasSizeLessThanOrEqualTo(120).endsWith(".");
        assertThat(AssistantGuard.clean("a".repeat(500), TOOLS, 120)).isEmpty();
    }

    @Test
    void markdownIsTurnedIntoWhatsAppStyle() {
        assertThat(AssistantGuard.clean("**Hola**, ¿qué día?", TOOLS, 400)).contains("*Hola*, ¿qué día?");
    }

    @Test
    void withNothingReturnedByToolsNoPriceOrTimeIsAllowedAtAll() {
        assertThat(AssistantGuard.clean("Cuesta $150.00", List.of(), 400)).isEmpty();
        assertThat(AssistantGuard.clean("A las 10:00 am", List.of(), 400)).isEmpty();
        assertThat(AssistantGuard.clean("¿Qué día te acomoda?", List.of(), 400)).isPresent();
    }
}
