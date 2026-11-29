package github.angellarios.chatbotai.service.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import github.angellarios.chatbotai.client.whatsapp.ListRow;
import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The message builders: the WhatsApp limits hold even with absurd data, and the rules about what is said (RN-01, RN-09, RN-10). */
public class MessagesTest {

    static final LocalDate TODAY = LocalDate.parse("2026-11-27");

    /** Shared with the conversation tests: every reply the bot gives must respect the WhatsApp Cloud API limits. */
    public static void assertWithinLimits(BotReply reply) {
        assertThat(reply.body().length()).as("body").isBetween(1, WhatsAppClient.BODY_CHARS);
        if (reply.kind() == BotReply.Kind.BUTTONS) {
            assertThat(reply.buttons()).hasSizeBetween(1, WhatsAppClient.MAX_BUTTONS);
            reply.buttons().forEach(b -> assertThat(b.title().length()).as(b.title()).isBetween(1, WhatsAppClient.BUTTON_TITLE_CHARS));
        }
        if (reply.kind() == BotReply.Kind.LIST) {
            assertThat(reply.buttonLabel().length()).isBetween(1, WhatsAppClient.LIST_BUTTON_CHARS);
            assertThat(reply.rows()).hasSizeBetween(1, WhatsAppClient.MAX_ROWS);
            for (ListRow row : reply.rows()) {
                assertThat(row.title().length()).as(row.title()).isBetween(1, WhatsAppClient.ROW_TITLE_CHARS);
                if (row.description() != null) {
                    assertThat(row.description().length()).isLessThanOrEqualTo(WhatsAppClient.ROW_DESCRIPTION_CHARS);
                }
            }
        }
    }

    static final CatalogItemResponse LONG_SERVICE = new CatalogItemResponse("LONG", "Un servicio con un nombre larguísimo que no cabe en una fila", 1_234_567_890, "MXN");

    @Test
    void theCatalogMenuListsNameAndPriceOnlyAndFitsWhatsApp() {
        BotReply menu = Messages.catalogMenu("Hola", List.of(new CatalogItemResponse("HAIRCUT", "Corte de cabello", 15_000, "MXN"), LONG_SERVICE));
        assertWithinLimits(menu);
        assertThat(menu.rows().getFirst().id()).isEqualTo("svc:HAIRCUT");
        assertThat(menu.rows().getFirst().title()).isEqualTo("Corte de cabello");
        assertThat(menu.rows().getFirst().description()).isEqualTo("$150.00");
    }

    @Test
    void aCatalogLargerThanTenIsCutToTen() {
        List<CatalogItemResponse> many = IntStream.range(0, 15).mapToObj(i -> new CatalogItemResponse("S" + i, "Servicio " + i, 100, "MXN")).toList();
        assertThat(Messages.catalogMenu("Hola", many).rows()).hasSize(10);
    }

    @Test
    void theDayMenuOffersAtMostEightDaysAndTheWayBack() {
        List<LocalDate> days = IntStream.range(0, 14).mapToObj(TODAY::plusDays).toList();
        BotReply menu = Messages.dayMenu(LONG_SERVICE, days, TODAY);
        assertWithinLimits(menu);
        assertThat(menu.rows()).hasSize(Messages.MAX_OFFERED_DAYS + 1);
        assertThat(menu.rows().getFirst().title()).isEqualTo("Hoy");
        assertThat(menu.rows().getLast().id()).isEqualTo(Messages.Ids.RESTART);
        assertThat(menu.body()).contains("$12,345,678.90");
    }

    @Test
    void theSlotMenuOffersAtMostFiveTimesAndOtherDay() {
        List<Messages.OfferedSlot> slots = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            slots.add(new Messages.OfferedSlot(Instant.parse("2026-12-01T16:00:00Z").plusSeconds(i * 900L), 600 + i * 15));
        }
        BotReply menu = Messages.slotMenu(LocalDate.parse("2026-12-01"), slots);
        assertWithinLimits(menu);
        assertThat(menu.rows()).hasSize(Messages.MAX_OFFERED_SLOTS + 1);
        assertThat(menu.rows().getFirst().id()).isEqualTo("slot:2026-12-01T16:00:00Z");
        assertThat(menu.rows().getFirst().title()).isEqualTo("10:00 am");
        assertThat(menu.rows().getLast().id()).isEqualTo(Messages.Ids.OTHER_DAY);
        assertThat(menu.body()).startsWith("Martes 1 de diciembre");
    }

    static final Messages.AppointmentSummary SUMMARY = new Messages.AppointmentSummary("Corte de cabello", 15_000, "MXN", LocalDate.parse("2026-12-01"), 990, "Ana López");

    @Test
    void theSummaryShowsServicePriceDateTimeAndNameAndSaysPaymentIsAtTheShop() {
        BotReply summary = Messages.confirmationSummary(SUMMARY, 5);
        assertWithinLimits(summary);
        assertThat(summary.body()).contains("Corte de cabello", "$150.00", "Martes 1 de diciembre", "4:30 pm", "Ana López")        // RN-09
                .contains("pago es directamente en la barbería").contains("5 minutos");                                            // RN-10
        assertThat(summary.buttons()).extracting(ReplyButton::id).containsExactly(Messages.Ids.CONFIRM_YES, Messages.Ids.CONFIRM_CHANGE, Messages.Ids.CONFIRM_CANCEL);
    }

    @Test
    void theConfirmationRepeatsTheDetailsAndTheReminder() {
        BotReply done = Messages.bookingConfirmed(SUMMARY);
        assertWithinLimits(done);
        assertThat(done.body()).contains("¡Listo, Ana!", "Corte de cabello", "$150.00", "4:30 pm", "pago es en la barbería");
    }

    @Test
    void aPrefixGoesInFrontOfTheMessageAndKeepsItsButtons() {
        BotReply with = Messages.confirmationSummary(SUMMARY, 5).withPrefix("Aviso");
        assertThat(with.body()).startsWith("Aviso\n\nRevisa tu cita");
        assertThat(with.buttons()).hasSize(3);
    }

    @Test
    void aReplyBecomesAnOutboundMessageForTheCustomersNumber() {
        var text = BotReply.text("Hola").toOutbound("5215512345678");
        assertThat(text.to()).isEqualTo("5215512345678");
        assertThat(text.kind().name()).isEqualTo("TEXT");
        var list = Messages.catalogMenu("x", List.of(LONG_SERVICE)).toOutbound("5215512345678");
        assertThat(list.kind().name()).isEqualTo("LIST");
        assertThat(list.rows()).hasSize(1);
    }

    @Test
    void noFixedTextMentionsADuration() {
        String all = String.join(" ", Messages.Texts.OFF_TOPIC, Messages.Texts.ASK_SERVICE, Messages.Texts.NOT_UNDERSTOOD, Messages.Texts.RESTART, Messages.Texts.NO_DAYS,
                Messages.Texts.NO_SLOTS, Messages.Texts.SLOT_TAKEN, Messages.Texts.SLOT_NOT_AVAILABLE, Messages.Texts.NO_EXACT_TIME, Messages.Texts.HOLD_EXPIRED,
                Messages.Texts.NOTHING_BOOKED, Messages.Texts.TECHNICAL_PROBLEM, Messages.Texts.activeLimit(2), Messages.Texts.nameSaved("Ana"));
        assertThat(all).doesNotContainPattern("\\d+ ?min");
    }
}
