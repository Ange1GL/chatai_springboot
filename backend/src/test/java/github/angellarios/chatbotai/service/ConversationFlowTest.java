package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.client.whatsapp.ListRow;
import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.dto.request.BlockCustomerRequest;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.ConversationEntity;
import github.angellarios.chatbotai.model.ConversationStep;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.ConversationRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.service.conversation.BotReply;
import github.angellarios.chatbotai.service.conversation.MessagesTest;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * The conversation from the customer's side, against the real database: every step of a booking, and what happens when
 * things go wrong. Time is controlled (Friday 06:00 in Mexico City), and WhatsApp is replaced by a recorder.
 */
@Import(ConversationFlowTest.TestClockConfig.class)
public class ConversationFlowTest extends ApiTestSupport {

    public static final Instant START = Instant.parse("2026-11-27T12:00:00Z");

    /** A clock the test moves by hand. */
    public static final class MutableClock extends Clock {
        public volatile Instant now = START;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    public static class TestClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    /** One message the bot sent. */
    record Sent(String kind, String to, String body, String buttonLabel, List<ReplyButton> buttons, List<ListRow> rows) {
        List<String> rowIds() {
            return rows == null ? List.of() : rows.stream().map(ListRow::id).toList();
        }

        List<String> rowTitles() {
            return rows == null ? List.of() : rows.stream().map(ListRow::title).toList();
        }
    }

    @MockitoBean
    WhatsAppClient whatsApp;
    @MockitoSpyBean
    BookingService booking;

    @Autowired
    ConversationService conversation;
    @Autowired
    MutableClock clock;
    @Autowired
    BlacklistService blacklist;
    @Autowired
    CustomerRepository customers;
    @Autowired
    AppointmentRepository appointments;
    @Autowired
    ConversationRepository conversations;

    final List<Sent> sent = new CopyOnWriteArrayList<>();
    final AtomicInteger messageIds = new AtomicInteger();
    CustomerEntity ana;

    @BeforeEach
    void setUp() {
        resetShop();
        jdbc.execute("truncate table blocked_customer, processed_message, job restart identity cascade");
        clock.now = START;
        sent.clear();
        doAnswer(i -> sent.add(new Sent("TEXT", i.getArgument(0), i.getArgument(1), null, null, null))).when(whatsApp).sendText(any(), any());
        doAnswer(i -> sent.add(new Sent("BUTTONS", i.getArgument(0), i.getArgument(1), null, i.getArgument(2), null))).when(whatsApp).sendButtons(any(), any(), any());
        doAnswer(i -> sent.add(new Sent("LIST", i.getArgument(0), i.getArgument(1), i.getArgument(2), null, i.getArgument(3)))).when(whatsApp).sendList(any(), any(), any(), any());
        ana = customer("5215512345678", "Ana");
    }

    CustomerEntity customer(String number, String name) {
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber(number);
        c.setName(name);
        return customers.saveAndFlush(c);
    }

    // ---------------------------------------------------------------- talking to the bot

    /** Delivers one message and returns the ONE reply the bot gave. */
    private Sent turn(CustomerEntity who, IncomingMessage.Kind kind, String text, String replyId) {
        int before = sent.size();
        CustomerEntity fresh = customers.findById(who.getId()).orElseThrow();
        conversation.handle(new IncomingMessage("wamid." + messageIds.incrementAndGet(), fresh.getWaNumber(), null, clock.instant().toString(), kind, text, replyId), fresh);
        assertThat(sent.size()).as("exactly one reply per turn").isEqualTo(before + 1);
        Sent reply = sent.getLast();
        assertThat(reply.to()).isEqualTo(fresh.getWaNumber());
        assertWithinWhatsAppLimits(reply);
        return reply;
    }

    Sent say(CustomerEntity who, String text) {
        return turn(who, IncomingMessage.Kind.TEXT, text, null);
    }

    Sent tap(CustomerEntity who, String rowId) {
        return turn(who, IncomingMessage.Kind.LIST, "x", rowId);
    }

    Sent say(String text) {
        return say(ana, text);
    }

    Sent tap(String rowId) {
        return tap(ana, rowId);
    }

    Sent press(String buttonId) {
        return turn(ana, IncomingMessage.Kind.BUTTON, "x", buttonId);
    }

    /** The limits of the WhatsApp Cloud API: the mocked client does not check them, so every reply is checked here. */
    private static void assertWithinWhatsAppLimits(Sent reply) {
        BotReply asReply = switch (reply.kind()) {
            case "TEXT" -> BotReply.text(reply.body());
            case "BUTTONS" -> BotReply.buttons(reply.body(), reply.buttons());
            default -> BotReply.list(reply.body(), reply.buttonLabel(), reply.rows());
        };
        MessagesTest.assertWithinLimits(asReply);
    }

    ConversationEntity state() {
        return conversations.findByCustomerId(ana.getId()).orElseThrow();
    }

    AppointmentEntity latestAppointment() {
        return appointments.findAll().stream().max(Comparator.comparing(AppointmentEntity::getId)).orElseThrow();
    }

    private static final String TUESDAY = "2026-12-01";
    private static final String TUESDAY_10AM = "slot:2026-12-01T16:00:00Z";

    /** Walks the taps to the summary of a hair cut on Tuesday 10:00 am. */
    private Sent reachSummary() {
        say("hola");
        tap("svc:HAIRCUT");
        tap("day:" + TUESDAY);
        return tap(TUESDAY_10AM);
    }

    // ================================================================ the happy path (RN-06, RN-09, RN-13)

    @Test
    void aWholeBookingWithOnlyTaps() {
        Sent menu = say("hola");
        assertThat(menu.kind()).isEqualTo("LIST");
        assertThat(menu.body()).contains("¡Hola Ana!", "Barbería");                       // RN-06: greeted by name
        assertThat(menu.rowIds()).containsExactly("svc:HAIRCUT", "svc:BEARD", "svc:COMBO");
        assertThat(menu.rows().getFirst().description()).isEqualTo("$150");              // RN-01: name and price
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_SERVICE);

        Sent days = tap("svc:HAIRCUT");
        assertThat(days.body()).contains("Corte de cabello ($150)", "¿Qué día");
        assertThat(days.rowIds()).hasSize(9).startsWith("day:2026-11-27", "day:2026-11-28", "day:2026-11-30", "day:" + TUESDAY).endsWith("menu:restart"); // Sunday is closed
        assertThat(days.rowTitles()).startsWith("Hoy", "Mañana", "Lun 30 nov", "Mar 1 dic");
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_DAY);
        assertThat(state().getSelectedServiceId()).isNotNull();

        Sent slots = tap("day:" + TUESDAY);
        assertThat(slots.body()).startsWith("Martes 1 de diciembre");
        assertThat(slots.rowIds()).hasSize(10).endsWith("menu:other-day");               // 9 times + "otro día"
        assertThat(slots.rowTitles().getFirst()).isEqualTo("10:00 am");                   // spread across the day, first and last included
        assertThat(slots.rowTitles().get(8)).isEqualTo("7:30 pm");
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_SLOT);
        assertThat(state().getSelectedDate()).isEqualTo(TUESDAY);

        Sent summary = tap(TUESDAY_10AM);
        assertThat(summary.kind()).isEqualTo("BUTTONS");
        assertThat(summary.body()).contains("Corte de cabello", "Martes 1 de diciembre, 10:00 am", "$150", "Ana")   // RN-09
                .contains("El pago es directamente en la barbería");                                                      // RN-10
        assertThat(summary.buttons()).extracting(ReplyButton::title).containsExactly("Confirmar", "Cambiar", "Cancelar");
        assertThat(state().getStep()).isEqualTo(ConversationStep.CONFIRMING);
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.HELD);   // the slot is held, not booked
        assertThat(state().getActiveAppointmentId()).isEqualTo(latestAppointment().getId());

        Sent done = press("confirm:yes");
        assertThat(done.kind()).isEqualTo("TEXT");
        assertThat(done.body()).contains("¡Listo, Ana!", "Martes 1 de diciembre, 10:00 am", "pago es en la barbería");
        AppointmentEntity booked = latestAppointment();
        assertThat(booked.getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(booked.getPriceSnapshot()).isEqualTo(150);
        assertThat(booked.getCustomerNameSnapshot()).isEqualTo("Ana");
        assertThat(state().getStep()).isEqualTo(ConversationStep.IDLE);
        assertThat(state().getActiveAppointmentId()).isNull();
    }

    @Test
    void noMessageOfABookingEverMentionsTheDurationOfAService() {
        reachSummary();
        press("confirm:yes");
        String everything = sent.stream().map(s -> s.body() + " " + (s.rows() == null ? "" : s.rows().toString()) + " " + (s.buttons() == null ? "" : s.buttons().toString()))
                .reduce("", (a, b) -> a + " " + b);
        assertThat(everything).doesNotContainPattern("\\b(30|20|45) ?min"); // RN-01: the duration is internal
        assertThat(everything).contains("5 minutos");                       // the hold time is fine to say
    }

    @Test
    void theFirstMessageCanSkipStraightToTheSummary() {
        Sent summary = say("Quiero un corte el martes a las 4 pm");
        assertThat(summary.kind()).isEqualTo("BUTTONS");
        assertThat(summary.body()).contains("Corte de cabello", "Martes 1 de diciembre, 4:00 pm", "$150");
        assertThat(state().getStep()).isEqualTo(ConversationStep.CONFIRMING);
    }

    @Test
    void aServiceInTheFirstMessageSkipsTheMenu() {
        Sent days = say("quiero una barba");
        assertThat(days.body()).contains("¡Hola Ana!", "Arreglo de barba ($100)");
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_DAY);

        Sent slots = say("mañana");
        assertThat(slots.body()).startsWith("Sábado 28 de noviembre");
        Sent summary = say("a las 4");
        assertThat(summary.kind()).isEqualTo("BUTTONS");
        assertThat(summary.body()).contains("Sábado 28 de noviembre, 4:00 pm", "Arreglo de barba");
    }

    @Test
    void aPartOfTheDayOffersOnlyTheTimesOfThatPart() {
        say("quiero un corte el martes por la tarde");
        Sent afternoon = say("mejor en la mañana");
        assertThat(afternoon.rowTitles()).contains("10:00 am").doesNotContain("4:00 pm");
        Sent late = say("más tarde");
        assertThat(late.rowTitles()).contains("7:30 pm").doesNotContain("10:00 am");
    }

    @Test
    void anHourWrittenWithWordsBooksThatTime() {
        say("quiero un corte el martes");
        Sent summary = say("a las 4 de la tarde");
        assertThat(summary.body()).contains("4:00 pm");
    }

    @Test
    void aTypedTimeThatIsNotFreeOffersTheNearestOnes() {
        say("quiero un corte el martes");                    // the slot list of Tuesday
        Sent near = say("a las 7:10 pm");                     // 7:10 is not on the grid
        assertThat(near.body()).contains("Ese horario ya está ocupado");
        assertThat(near.rowTitles()).contains("7:15 pm");
    }

    @Test
    void theComboLastsLongerButTheCustomerOnlySeesItsPrice() {
        say("hola");
        tap("svc:COMBO");
        tap("day:" + TUESDAY);
        Sent summary = tap(TUESDAY_10AM);
        assertThat(summary.body()).contains("Corte + barba", "$220").doesNotContain("45");
        assertThat(latestAppointment().getEndsAt()).isEqualTo(Instant.parse("2026-12-01T16:45:00Z"));
    }

    // ================================================================ confirming (RN-09)

    @Test
    void confirmingWithWordsWorks() {
        for (String word : new String[] {"sí", "dale", "perfecto, agéndala"}) {
            setUp();
            reachSummary();
            assertThat(say(word).body()).as(word).contains("¡Listo, Ana!");
            assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        }
    }

    @Test
    void doubtOrHedgingNeverConfirmsAndTheHoldStays() {
        for (String hedge : new String[] {"no sé si confirmar", "tal vez", "¿puedo confirmar luego?", "sí pero mejor a las 5"}) {
            setUp();                // a fresh summary for each: two misses in a row would (rightly) show the fixed menu
            reachSummary();
            Sent reply = say(hedge);
            assertThat(reply.kind()).as(hedge).isEqualTo("BUTTONS");
            assertThat(reply.body()).contains("Revisa tu cita");
            assertThat(latestAppointment().getStatus()).as(hedge).isEqualTo(AppointmentStatus.HELD);
        }
    }

    @Test
    void sayingNoReleasesTheSlot() {
        reachSummary();
        assertThat(say("no").body()).isEqualTo("Listo, no agendé nada. Cuando quieras agendar, escríbeme 👋");
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        assertThat(state().getStep()).isEqualTo(ConversationStep.IDLE);
        // the slot is free for someone else at once
        CustomerEntity luis = customer("5215598765432", "Luis");
        assertThat(say(luis, "quiero un corte el martes a las 10 am").kind()).isEqualTo("BUTTONS");
    }

    @Test
    void theCancelButtonAlsoReleasesTheSlot() {
        reachSummary();
        assertThat(press("confirm:cancel").body()).contains("no agendé nada");
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
    }

    @Test
    void changingGoesBackToTheMenuAndReleasesTheSlot() {
        reachSummary();
        Sent menu = press("confirm:change");
        assertThat(menu.kind()).isEqualTo("LIST");
        assertThat(menu.body()).contains("Sin problema.");
        assertThat(menu.rowIds()).contains("svc:HAIRCUT");
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_SERVICE);
        assertThat(state().getActiveAppointmentId()).isNull();
    }

    @Test
    void sayingChangeInWordsDoesTheSame() {
        reachSummary();
        assertThat(say("quiero cambiar la hora").body()).contains("Sin problema.");
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
    }

    // ================================================================ when the slot is lost (RN-22, RN-24)

    @Test
    void aSlotTakenWhileChoosingSaysSoAndOffersTheNearestOnes() {
        say("hola");
        tap("svc:HAIRCUT");
        Sent slots = tap("day:" + TUESDAY);
        assertThat(slots.rowIds()).contains(TUESDAY_10AM);

        CustomerEntity luis = customer("5215598765432", "Luis");
        booking.createHold(luis.getId(), "HAIRCUT", Instant.parse("2026-12-01T16:00:00Z"), null, clock.instant());   // someone else got there first

        Sent again = tap(TUESDAY_10AM);
        assertThat(again.kind()).isEqualTo("LIST");
        assertThat(again.body()).startsWith("Ese horario ya no está disponible 😕");
        // the nearest free ones, never the taken time nor the 10:15 that would overlap it
        assertThat(again.rowTitles()).doesNotContain("10:00 am", "10:15 am").startsWith("10:30 am", "10:45 am", "11:00 am");
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_SLOT);
        assertThat(appointments.findAll().stream().filter(a -> a.getCustomerId().equals(ana.getId()))).isEmpty();
    }

    @Test
    void aHoldThatRanOutSaysSoAndShowsTheTimesAgain() {
        reachSummary();
        clock.now = clock.now.plus(Duration.ofMinutes(6));        // the hold lasts 5
        Sent reply = press("confirm:yes");
        assertThat(reply.kind()).isEqualTo("LIST");
        assertThat(reply.body()).startsWith("Se acabó el tiempo para confirmar");
        assertThat(reply.rowTitles()).contains("10:00 am");        // free again
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_SLOT);
        // and the customer can simply pick again
        assertThat(tap(TUESDAY_10AM).kind()).isEqualTo("BUTTONS");
    }

    @Test
    void aConversationLeftHalfDoneForThirtyMinutesStartsOverAndFreesItsSlot() {
        reachSummary();
        AppointmentEntity held = latestAppointment();
        clock.now = clock.now.plus(Duration.ofMinutes(31));
        Sent reply = say("hola");
        assertThat(reply.kind()).isEqualTo("LIST");
        assertThat(reply.body()).contains("¡Hola Ana!");           // a fresh start, not "not understood"
        assertThat(appointments.findById(held.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_SERVICE);
    }

    // ================================================================ not understood (RN-11, RN-12)

    @Test
    void theFirstMissGetsOneLineAndTheSameQuestionTheSecondTheFixedMenu() {
        say("hola");
        tap("svc:HAIRCUT");
        Sent first = say("asdf qwer");
        assertThat(first.body()).startsWith("Solo puedo ayudarte a agendar tu cita en la barbería.");
        assertThat(first.rowIds()).contains("day:" + TUESDAY);      // the same question: the days again
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_DAY);
        assertThat(state().getFailedAttempts()).isEqualTo(1);

        Sent second = say("zzz");
        assertThat(second.body()).startsWith("No logré entenderte 🙈. Mejor elige una opción:");
        assertThat(second.rowIds()).containsExactly("svc:HAIRCUT", "svc:BEARD", "svc:COMBO");   // the fixed menu of services
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_SERVICE);
        assertThat(state().getFailedAttempts()).isZero();
    }

    @Test
    void aMissInTheMiddleOfTheSummaryRepeatsTheSummaryAndTwoMissesFreeTheHold() {
        reachSummary();
        Sent first = say("qué clima hace");
        assertThat(first.kind()).isEqualTo("BUTTONS");
        assertThat(first.body()).contains("Solo puedo ayudarte", "Revisa tu cita");
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.HELD);

        Sent second = say("y el fútbol?");
        assertThat(second.body()).startsWith("No logré entenderte");
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
    }

    @Test
    void anUnderstoodMessageStartsTheCountAgain() {
        say("hola");
        tap("svc:HAIRCUT");
        say("asdf");                                                  // miss 1
        tap("day:" + TUESDAY);                                        // understood
        assertThat(state().getFailedAttempts()).isZero();
        assertThat(say("xyz").body()).startsWith("Solo puedo ayudarte"); // miss 1 again, not the menu
    }

    @Test
    void aPictureOrOtherUnsupportedMessageAtTheStartJustShowsTheMenu() {
        Sent reply = turn(ana, IncomingMessage.Kind.OTHER, null, null);
        assertThat(reply.kind()).isEqualTo("LIST");
        assertThat(reply.rowIds()).contains("svc:HAIRCUT");
    }

    @Test
    void menuOrInicioStartsOverFromAnywhereAndFreesTheSlot() {
        reachSummary();
        Sent menu = say("menu");
        assertThat(menu.body()).contains("Claro, empecemos de nuevo.");
        assertThat(menu.rowIds()).contains("svc:HAIRCUT");
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        tap("svc:BEARD");
        assertThat(tap("menu:restart").body()).contains("Claro, empecemos de nuevo.");   // the "change service" row too
    }

    @Test
    void otherDayGoesBackToTheDays() {
        say("hola");
        tap("svc:HAIRCUT");
        tap("day:" + TUESDAY);
        Sent days = tap("menu:other-day");
        assertThat(days.rowIds()).contains("day:2026-11-27");
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_DAY);
    }

    @Test
    void aForgedOrStaleTapIsNotTrusted() {
        say("hola");
        tap("svc:HAIRCUT");
        tap("day:" + TUESDAY);
        // a slot id that is not a time: never a booking, never a crash
        assertThat(tap("slot:not-a-time").body()).contains("Solo puedo ayudarte");
        assertThat(appointments.count()).isZero();
        // a slot that is not on the grid is refused by the booking layer and the customer is offered real ones
        Sent offGrid = tap("slot:2026-12-01T16:10:00Z");
        assertThat(offGrid.body()).startsWith("Ese horario no está disponible");
        assertThat(appointments.count()).isZero();
    }

    // ================================================================ the name (RN-08)

    @Test
    void aCustomerWithoutANameIsAskedOnceAndTheNameIsKept() {
        CustomerEntity nameless = customer("5215500000001", null);
        Sent ask = say(nameless, "hola");
        assertThat(ask.kind()).isEqualTo("TEXT");
        assertThat(ask.body()).contains("¿con qué nombre agendo tu cita?");
        assertThat(conversations.findByCustomerId(nameless.getId()).orElseThrow().getStep()).isEqualTo(ConversationStep.AWAITING_NAME);

        Sent menu = say(nameless, "Soy Pedro López");
        assertThat(menu.kind()).isEqualTo("LIST");
        assertThat(menu.body()).contains("Gracias, Pedro.");
        assertThat(customers.findById(nameless.getId()).orElseThrow().getName()).isEqualTo("Pedro López");

        tap(nameless, "svc:HAIRCUT");
        tap(nameless, "day:" + TUESDAY);
        assertThat(tap(nameless, TUESDAY_10AM).body()).contains("Pedro López");
    }

    @Test
    void anUnreadableNameIsAskedAgainOnceThenTheBookingContinuesAsCliente() {
        CustomerEntity nameless = customer("5215500000002", null);
        say(nameless, "hola");
        assertThat(say(nameless, "12345").body()).isEqualTo("No alcancé a leer tu nombre. ¿Cómo te llamas?");
        Sent menu = say(nameless, "???");
        assertThat(menu.kind()).isEqualTo("LIST");
        assertThat(customers.findById(nameless.getId()).orElseThrow().getName()).isEqualTo("Cliente");
    }

    @Test
    void aTapInsteadOfANameCountsAsUnreadable() {
        CustomerEntity nameless = customer("5215500000003", null);
        say(nameless, "hola");
        assertThat(tap(nameless, "svc:HAIRCUT").body()).contains("No alcancé a leer tu nombre");
        assertThat(customers.findById(nameless.getId()).orElseThrow().getName()).isNull();
    }

    // ================================================================ the booking rules reach the customer in plain words

    @Test
    void aThirdActiveAppointmentIsRefusedKindly() {
        booking.confirm(booking.createHold(ana.getId(), "HAIRCUT", Instant.parse("2026-12-01T17:00:00Z"), null, clock.instant()).getId(), ana.getId(), clock.instant());
        booking.confirm(booking.createHold(ana.getId(), "HAIRCUT", Instant.parse("2026-12-01T18:00:00Z"), null, clock.instant()).getId(), ana.getId(), clock.instant());
        say("hola");
        tap("svc:HAIRCUT");
        tap("day:" + TUESDAY);
        Sent reply = tap(TUESDAY_10AM);
        assertThat(reply.kind()).isEqualTo("TEXT");
        assertThat(reply.body()).isEqualTo("Ya tienes 2 citas activas. Cuando termine una, podrás agendar otra.");
        assertThat(state().getStep()).isEqualTo(ConversationStep.IDLE);
    }

    @Test
    void someoneBlockedInTheMiddleOfTheConversationGetsTheShopsFixedMessageNeverTheReason() {
        reachSummary();
        createUser(UserRole.ADMIN, "owner@example.com");
        Long actor = users.findByEmail("owner@example.com").orElseThrow().getId();
        blacklist.block(actor, new BlockCustomerRequest("5215512345678", "Ana", "No se presentó 3 veces"));

        Sent reply = press("confirm:yes");
        assertThat(reply.body()).isEqualTo(shopService.get().blockedMessage()).doesNotContain("presentó").doesNotContainIgnoringCase("lista negra");
        assertThat(latestAppointment().getStatus()).isEqualTo(AppointmentStatus.HELD);   // never confirmed; it will expire
        assertThat(state().getStep()).isEqualTo(ConversationStep.IDLE);
    }

    @Test
    void aBlockedCustomerCannotEvenHoldASlotFromTheTaps() {
        say("hola");
        tap("svc:HAIRCUT");
        tap("day:" + TUESDAY);
        createUser(UserRole.ADMIN, "owner@example.com");
        blacklist.block(users.findByEmail("owner@example.com").orElseThrow().getId(), new BlockCustomerRequest("5215512345678", null, "x"));
        assertThat(tap(TUESDAY_10AM).body()).isEqualTo(shopService.get().blockedMessage());
        assertThat(appointments.count()).isZero();
    }

    @Test
    void whenNothingIsFreeTheCustomerIsToldInsteadOfShownAnEmptyList() {
        jdbc.update("delete from business_hours");
        Sent reply = say("quiero un corte");
        assertThat(reply.kind()).isEqualTo("TEXT");
        assertThat(reply.body()).startsWith("Por ahora no tengo horarios disponibles");
    }

    @Test
    void aDayWithNoRoomLeftSendsTheCustomerBackToTheDays() {
        say("hola");
        tap("svc:HAIRCUT");
        tap("day:" + TUESDAY);
        jdbc.update("delete from business_hours where weekday = 2");   // Tuesday closes while the customer is choosing
        Sent reply = tap("menu:other-day");
        assertThat(reply.rowIds()).doesNotContain("day:" + TUESDAY);
        Sent day = say("el martes");                                  // typing the closed day
        assertThat(day.kind()).isEqualTo("LIST");
        assertThat(day.body()).startsWith("Ese día no tengo horarios disponibles");
        assertThat(day.rowIds()).doesNotContain("day:" + TUESDAY);
    }

    @Test
    void aDisabledServiceIsNotOfferedAndNotUnderstood() {
        jdbc.update("update service set is_active = false where code = 'BEARD'");
        catalogService.clearCache();
        assertThat(say("hola").rowIds()).containsExactly("svc:HAIRCUT", "svc:COMBO");
        Sent reply = say("quiero una barba");
        assertThat(reply.body()).contains("Solo puedo ayudarte");
    }

    @Test
    void anEmptyCatalogSaysSo() {
        jdbc.update("update service set is_active = false");
        catalogService.clearCache();
        assertThat(say("hola").body()).isEqualTo("Por ahora no tengo servicios disponibles. Intenta de nuevo más tarde 🙏");
    }

    @Test
    void anUnexpectedFailureAnswersWithATechnicalProblemAndKeepsTheStateSoNothingIsBookedTwice() {
        say("hola");
        tap("svc:HAIRCUT");
        tap("day:" + TUESDAY);
        doThrow(new IllegalStateException("database down")).when(booking).createHold(any(), any(), any(), any(), any());

        Sent reply = tap(TUESDAY_10AM);
        assertThat(reply.body()).isEqualTo("Tuve un problema técnico. ¿Me escribes de nuevo en un momento? 🙏");
        assertThat(state().getStep()).isEqualTo(ConversationStep.SELECTING_SLOT);   // still where the customer was
        assertThat(appointments.count()).isZero();
    }

    // ================================================================ state, history, isolation (RN-32)

    @Test
    void theStateLivesInTheDatabaseAndEveryMessageIsStoredInOrder() {
        reachSummary();
        ConversationEntity row = state();
        assertThat(row.getStep()).isEqualTo(ConversationStep.CONFIRMING);
        assertThat(row.getLastMessageAt()).isEqualTo(clock.instant());

        List<String> history = jdbc.queryForList("select direction || ': ' || body from conversation_message order by conversation_message_id", String.class);
        assertThat(history).hasSize(8);
        assertThat(history.get(0)).isEqualTo("IN: hola");
        assertThat(history.get(1)).startsWith("OUT: ¡Hola Ana!");
        assertThat(history.get(2)).isEqualTo("IN: [lista] x");
        assertThat(history.get(7)).startsWith("OUT: Revisa tu cita");
    }

    @Test
    void theNextTurnReadsTheStateFromTheDatabaseNotFromMemory() {
        reachSummary();
        // forget everything the app could remember in memory: the next message must still be understood from the row alone
        shopService.clearCache();
        catalogService.clearCache();
        assertThat(press("confirm:yes").body()).contains("¡Listo, Ana!");
    }

    @Test
    void oneCustomersConversationNeverTouchesAnothers() {
        reachSummary();
        CustomerEntity luis = customer("5215598765432", "Luis");
        assertThat(say(luis, "hola").body()).contains("¡Hola Luis!");
        assertThat(state().getStep()).isEqualTo(ConversationStep.CONFIRMING);                       // Ana is still at her summary
        assertThat(conversations.findByCustomerId(luis.getId()).orElseThrow().getStep()).isEqualTo(ConversationStep.SELECTING_SERVICE);
        assertThat(press("confirm:yes").body()).contains("¡Listo, Ana!");
    }

    @Test
    void fiveMessagesFromOneCustomerAtTheSameTimeAreHandledOneAtATime() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    CustomerEntity fresh = customers.findById(ana.getId()).orElseThrow();
                    conversation.handle(new IncomingMessage("wamid.par." + messageIds.incrementAndGet(), fresh.getWaNumber(), null, clock.instant().toString(),
                            IncomingMessage.Kind.TEXT, "hola", null), fresh);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertThat(sent).hasSize(5);                                                   // one reply each
        assertThat(jdbc.queryForObject("select count(*) from conversation_message", Integer.class)).isEqualTo(10);
        assertThat(jdbc.queryForObject("select count(*) from conversation", Integer.class)).isEqualTo(1);
    }

    @Test
    void sixCustomersWritingAtTheSameTimeEachGetTheirOwnConversation() throws Exception {
        List<CustomerEntity> people = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            people.add(customer("52155000010" + i, "Cliente " + i));
        }
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (CustomerEntity person : people) {
                futures.add(pool.submit(() -> {
                    start.await();
                    conversation.handle(new IncomingMessage("wamid.new." + messageIds.incrementAndGet(), person.getWaNumber(), null, clock.instant().toString(),
                            IncomingMessage.Kind.TEXT, "hola", null), person);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertThat(sent).hasSize(6);
        assertThat(jdbc.queryForObject("select count(*) from conversation", Integer.class)).isEqualTo(6);
    }

    // ================================================================ the number of queries

    @Test
    void theDayMenuCostsTheSameFewQueriesWhateverTheNumberOfAppointments() throws Exception {
        say("hola");
        tap("svc:HAIRCUT"); // warm the caches
        say("menu");
        say("hola");
        long empty = countStatements(() -> tap("svc:HAIRCUT"));

        CustomerEntity luis = customer("5215598765432", "Luis");
        for (int i = 0; i < 12; i++) {
            jdbc.update("insert into appointment (customer_id, service_id, status, starts_at, ends_at, price_snapshot, duration_minutes_snapshot, customer_name_snapshot) "
                            + "select ?, service_id, 'CANCELLED', ?::timestamptz, ?::timestamptz, 150, 30, 'Luis' from service where code = 'HAIRCUT'",
                    luis.getId(), "2026-12-0" + (1 + i % 5) + "T1" + (i % 6) + ":00:00Z", "2026-12-0" + (1 + i % 5) + "T1" + (i % 6) + ":30:00Z");
        }
        say("menu");
        say("hola");
        long busy = countStatements(() -> tap("svc:HAIRCUT"));
        assertThat(busy).isEqualTo(empty);
    }
}
