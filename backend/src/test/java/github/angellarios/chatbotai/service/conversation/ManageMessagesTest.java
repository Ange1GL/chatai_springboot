package github.angellarios.chatbotai.service.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The words and messages of "mis citas" (RN-35, RN-36). */
class ManageMessagesTest {

    static final Messages.AppointmentSummary SUMMARY = new Messages.AppointmentSummary("Corte de cabello", 15_000, "MXN", LocalDate.parse("2026-12-01"), 990, "Ana López");

    @ParameterizedTest
    @ValueSource(strings = {"reprogramar", "quiero reprogramarla", "moverla a otro día", "cambiarla", "otra fecha", "reagendar"})
    void movingIsRecognised(String text) {
        assertThat(Interpreter.wantsReschedule(text)).as(text).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"cancelar", "cancélala", "quiero cancelar", "anular mi cita"})
    void cancellingIsRecognised(String text) {
        assertThat(Interpreter.wantsCancel(text)).as(text).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"hola", "gracias", "sí", "no", ""})
    void otherWordsAreNeither(String text) {
        assertThat(Interpreter.wantsReschedule(text)).as(text).isFalse();
        assertThat(Interpreter.wantsCancel(text)).as(text).isFalse();
    }

    @Test
    void theListShowsAtMostNineAppointmentsAndTheWayBackAndFitsWhatsApp() {
        List<Messages.UpcomingAppointment> many = IntStream.range(0, 15).mapToObj(i -> new Messages.UpcomingAppointment((long) i, "Un servicio con un nombre larguísimo " + i, LocalDate.parse("2026-12-01"), 990)).toList();
        BotReply list = Messages.myAppointments(many);
        MessagesTest.assertWithinLimits(list);
        assertThat(list.rows()).hasSize(10);
        assertThat(list.rows().getLast().id()).isEqualTo(Messages.Ids.RESTART);
        assertThat(list.rows().getFirst().id()).isEqualTo("appt:0");
        assertThat(list.rows().getFirst().description()).isEqualTo("Martes 1 de diciembre · 4:30 pm");
    }

    @Test
    void theActionsOfOneAppointmentAreMoveCancelBackAndNeverShowTheDuration() {
        BotReply actions = Messages.appointmentActions(SUMMARY, true, 2);
        MessagesTest.assertWithinLimits(actions);
        assertThat(actions.buttons()).extracting(ReplyButton::id).containsExactly(Messages.Ids.MANAGE_RESCHEDULE, Messages.Ids.MANAGE_CANCEL, Messages.Ids.MANAGE_BACK);
        assertThat(actions.body()).contains("Corte de cabello", "$150.00", "4:30 pm").doesNotContainPattern("\\d+ ?min");
    }

    @Test
    void afterTheCutOffOnlyBackRemainsAndTheShopIsMentioned() {
        BotReply actions = Messages.appointmentActions(SUMMARY, false, 2);
        MessagesTest.assertWithinLimits(actions);
        assertThat(actions.buttons()).extracting(ReplyButton::id).containsExactly(Messages.Ids.MANAGE_BACK);
        assertThat(actions.body()).contains("menos de 2 horas", "barbería");
    }

    @Test
    void cancellingIsAskedAsAYesOrNoQuestion() {
        BotReply question = Messages.cancelQuestion(SUMMARY);
        MessagesTest.assertWithinLimits(question);
        assertThat(question.buttons()).extracting(ReplyButton::id).containsExactly(Messages.Ids.CANCEL_YES, Messages.Ids.CANCEL_NO);
        MessagesTest.assertWithinLimits(Messages.appointmentCancelled(SUMMARY));
    }

    @Test
    void theMenuKeepsRoomForMyAppointmentsEvenWithTenServices() {
        List<CatalogItemResponse> ten = IntStream.range(0, 10).mapToObj(i -> new CatalogItemResponse("S" + i, "Servicio " + i, 100, "MXN")).toList();
        BotReply menu = Messages.catalogMenu("Hola", ten, true);
        MessagesTest.assertWithinLimits(menu);
        assertThat(menu.rows()).hasSize(10);
        assertThat(menu.rows().getLast().id()).isEqualTo(Messages.Ids.MY_APPOINTMENTS);
        assertThat(Messages.catalogMenu("Hola", ten, false).rows()).hasSize(10).noneMatch(r -> Messages.Ids.MY_APPOINTMENTS.equals(r.id()));
    }

    @Test
    void theNewFixedTextsMentionNoDuration() {
        String all = String.join(" ", Messages.Texts.NO_UPCOMING, Messages.Texts.APPOINTMENT_GONE, Messages.Texts.KEPT, Messages.Texts.RESCHEDULE_ABORTED,
                Messages.Texts.RESCHEDULE_REVIEW, Messages.Texts.RESCHEDULED, Messages.Texts.SERVICE_NOT_AVAILABLE, Messages.Texts.tooLate(2), Messages.Texts.rescheduleIntro(SUMMARY));
        assertThat(all).doesNotContainPattern("\\d+ ?min");
    }
}
