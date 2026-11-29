package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.client.whatsapp.ListRow;
import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.exception.ChangeTooLateException;
import github.angellarios.chatbotai.exception.InvalidStatusTransitionException;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.service.conversation.Messages;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessage;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * "Mis citas" from the customer's side (RN-35, RN-36, RN-37): look at, cancel and move their own appointments, against the
 * real database. Time is Friday 06:00 in Mexico City; the appointments are on Monday and Tuesday.
 */
@Import(ConversationFlowTest.TestClockConfig.class)
class ConversationManageTest extends ApiTestSupport {

    static final LocalDate MONDAY = LocalDate.parse("2026-11-30");
    static final LocalDate TUESDAY = LocalDate.parse("2026-12-01");

    record Sent(String kind, String body, List<String> ids, List<String> titles) {
    }

    @MockitoBean
    WhatsAppClient whatsApp;

    @Autowired
    ConversationService conversation;
    @Autowired
    BookingService booking;
    @Autowired
    AvailabilityService availability;
    @Autowired
    ConversationFlowTest.MutableClock clock;
    @Autowired
    CustomerRepository customers;

    final List<Sent> sent = new CopyOnWriteArrayList<>();
    final AtomicInteger messageIds = new AtomicInteger();
    CustomerEntity ana;

    @BeforeEach
    void setUp() {
        resetShop();
        jdbc.execute("truncate table blocked_customer, processed_message, job restart identity cascade");
        clock.now = ConversationFlowTest.START;
        sent.clear();
        doAnswer(i -> sent.add(new Sent("TEXT", i.getArgument(1), List.of(), List.of()))).when(whatsApp).sendText(any(), any());
        doAnswer(i -> sent.add(new Sent("BUTTONS", i.getArgument(1), i.<List<ReplyButton>>getArgument(2).stream().map(ReplyButton::id).toList(),
                i.<List<ReplyButton>>getArgument(2).stream().map(ReplyButton::title).toList()))).when(whatsApp).sendButtons(any(), any(), any());
        doAnswer(i -> sent.add(new Sent("LIST", i.getArgument(1), i.<List<ListRow>>getArgument(3).stream().map(ListRow::id).toList(),
                i.<List<ListRow>>getArgument(3).stream().map(ListRow::title).toList()))).when(whatsApp).sendList(any(), any(), any(), any());
        ana = customer("5215512345678", "Ana López");
    }

    CustomerEntity customer(String number, String name) {
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber(number);
        c.setName(name);
        return customers.saveAndFlush(c);
    }

    private Sent send(CustomerEntity who, IncomingMessage.Kind kind, String text, String replyId) {
        int before = sent.size();
        CustomerEntity fresh = customers.findById(who.getId()).orElseThrow();
        conversation.handle(new IncomingMessage("wamid." + messageIds.incrementAndGet(), fresh.getWaNumber(), null, clock.instant().toString(), kind, text, replyId), fresh);
        assertThat(sent.size()).as("exactly one reply per turn").isEqualTo(before + 1);
        return sent.getLast();
    }

    Sent say(String text) {
        return send(ana, IncomingMessage.Kind.TEXT, text, null);
    }

    Sent tap(String id) {
        return send(ana, IncomingMessage.Kind.LIST, "x", id);
    }

    Sent press(String id) {
        return send(ana, IncomingMessage.Kind.BUTTON, "x", id);
    }

    /** A CONFIRMED appointment for {@code who}: the {@code index}-th free haircut slot of {@code day}. */
    Long confirmedAppointment(CustomerEntity who, LocalDate day, int index) {
        Instant start = availability.getSlots("HAIRCUT", day, ConversationFlowTest.START).get(index).startsAt();
        Long id = booking.createHold(who.getId(), "HAIRCUT", start, null, ConversationFlowTest.START).getId();
        booking.confirm(id, who.getId(), ConversationFlowTest.START);
        return id;
    }

    String status(Long appointmentId) {
        return jdbc.queryForObject("select status from appointment where appointment_id = ?", String.class, appointmentId);
    }

    List<String> statuses() {
        return jdbc.queryForList("select status from appointment order by appointment_id", String.class);
    }

    // ---------------------------------------------------------------- the menu and the list

    @Test
    void theMenuOffersMyAppointmentsOnlyToSomeoneWithAnUpcomingOne() {
        assertThat(say("hola").ids()).noneMatch(Messages.Ids.MY_APPOINTMENTS::equals);
        confirmedAppointment(ana, MONDAY, 0);
        assertThat(say("hola").ids()).last().isEqualTo(Messages.Ids.MY_APPOINTMENTS);
    }

    @Test
    void sayingMyAppointmentsListsThemWithServiceDayAndTimeAndNoDuration() {
        Long id = confirmedAppointment(ana, MONDAY, 0);

        Sent list = say("mis citas");

        assertThat(list.kind()).isEqualTo("LIST");
        assertThat(list.ids()).contains(Messages.Ids.appointment(id));
        assertThat(list.titles()).contains("Corte de cabello");
        assertThat(list.body()).doesNotContainPattern("\\d+ ?min");
    }

    @Test
    void withNoUpcomingAppointmentTheBotSaysSoAndShowsTheMenu() {
        Sent reply = say("mis citas");
        assertThat(reply.body()).contains(Messages.Texts.NO_UPCOMING);
        assertThat(reply.ids()).anyMatch(id -> id.startsWith(Messages.Ids.SERVICE_PREFIX));
    }

    @Test
    void anotherCustomersAppointmentIsNeverShownOrReachable() {
        CustomerEntity luis = customer("5215598765432", "Luis");
        Long luisAppointment = confirmedAppointment(luis, MONDAY, 0);
        Long anaAppointment = confirmedAppointment(ana, MONDAY, 4);

        Sent list = say("mis citas");
        assertThat(list.ids()).contains(Messages.Ids.appointment(anaAppointment)).doesNotContain(Messages.Ids.appointment(luisAppointment));

        // a forged tap on someone else's appointment looks like "not active"
        assertThat(tap(Messages.Ids.appointment(luisAppointment)).body()).contains(Messages.Texts.APPOINTMENT_GONE);
        assertThat(status(luisAppointment)).isEqualTo("CONFIRMED");
    }

    // ---------------------------------------------------------------- cancelling (RN-35, RN-37)

    @Test
    void cancellingAsksForConfirmationFirstAndThenFreesTheSlot() {
        Long id = confirmedAppointment(ana, MONDAY, 0);
        Instant start = jdbc.queryForObject("select starts_at from appointment where appointment_id = ?", java.sql.Timestamp.class, id).toInstant();
        assertThat(availability.getSlots("HAIRCUT", MONDAY, ConversationFlowTest.START)).noneMatch(s -> s.startsAt().equals(start));
        say("mis citas");
        Sent actions = tap(Messages.Ids.appointment(id));
        assertThat(actions.ids()).containsExactly(Messages.Ids.MANAGE_RESCHEDULE, Messages.Ids.MANAGE_CANCEL, Messages.Ids.MANAGE_BACK);

        Sent question = press(Messages.Ids.MANAGE_CANCEL);
        assertThat(question.ids()).containsExactly(Messages.Ids.CANCEL_YES, Messages.Ids.CANCEL_NO);
        assertThat(status(id)).as("nothing is cancelled before the yes").isEqualTo("CONFIRMED");

        Sent done = press(Messages.Ids.CANCEL_YES);
        assertThat(done.body()).contains("cancelada").contains("Corte de cabello");
        assertThat(status(id)).isEqualTo("CANCELLED");
        // RN-37: the slot is free at once
        assertThat(availability.getSlots("HAIRCUT", MONDAY, ConversationFlowTest.START)).anyMatch(s -> s.startsAt().equals(start));
    }

    @Test
    void answeringNoKeepsTheAppointment() {
        Long id = confirmedAppointment(ana, MONDAY, 0);
        say("quiero cancelar mi cita");
        tap(Messages.Ids.appointment(id));
        press(Messages.Ids.MANAGE_CANCEL);

        assertThat(say("no").body()).contains(Messages.Texts.KEPT);
        assertThat(status(id)).isEqualTo("CONFIRMED");
    }

    @Test
    void aTypedYesAfterTheQuestionCancelsButAHedgeDoesNot() {
        Long id = confirmedAppointment(ana, MONDAY, 0);
        say("mis citas");
        tap(Messages.Ids.appointment(id));
        say("cancelar");                                       // typed instead of the button
        say("sí pero mejor no");                               // hedged: not a yes
        assertThat(status(id)).isEqualTo("CONFIRMED");
        say("sí");
        assertThat(status(id)).isEqualTo("CANCELLED");
    }

    @Test
    void closerThanTheCutOffTheCustomerCannotCancelOrMoveButTheShopCan() {
        Long id = confirmedAppointment(ana, MONDAY, 0);
        Instant start = jdbc.queryForObject("select starts_at from appointment where appointment_id = ?", java.sql.Timestamp.class, id).toInstant();
        clock.now = start.minusSeconds(3600);                  // one hour before; the cut-off is 2 hours

        say("mis citas");
        Sent actions = tap(Messages.Ids.appointment(id));
        assertThat(actions.ids()).containsExactly(Messages.Ids.MANAGE_BACK);
        assertThat(actions.body()).contains("menos de 2 horas").contains("barbería");

        assertThatThrownBy(() -> booking.cancelByCustomer(id, ana.getId(), clock.now)).isInstanceOf(ChangeTooLateException.class);
        assertThat(status(id)).isEqualTo("CONFIRMED");
        booking.cancel(id, null, clock.now);                   // the shop has no cut-off
        assertThat(status(id)).isEqualTo("CANCELLED");
    }

    @Test
    void justOutsideTheCutOffItStillWorks() {
        Long id = confirmedAppointment(ana, MONDAY, 0);
        Instant start = jdbc.queryForObject("select starts_at from appointment where appointment_id = ?", java.sql.Timestamp.class, id).toInstant();
        clock.now = start.minusSeconds(2 * 3600);
        booking.cancelByCustomer(id, ana.getId(), clock.now);
        assertThat(status(id)).isEqualTo("CANCELLED");
    }

    // ---------------------------------------------------------------- moving (RN-36)

    @Test
    void movingKeepsTheOldAppointmentUntilTheNewTimeIsConfirmedAndThenSwapsThem() {
        Long old = confirmedAppointment(ana, MONDAY, 0);
        say("mis citas");
        tap(Messages.Ids.appointment(old));

        Sent days = press(Messages.Ids.MANAGE_RESCHEDULE);
        assertThat(days.body()).contains("sigue en pie");
        assertThat(days.ids()).contains(Messages.Ids.day(TUESDAY));

        Sent slots = tap(Messages.Ids.day(TUESDAY));
        String slotId = slots.ids().getFirst();
        assertThat(slotId).startsWith(Messages.Ids.SLOT_PREFIX);

        Sent summary = tap(slotId);
        assertThat(summary.ids()).containsExactly(Messages.Ids.CONFIRM_YES, Messages.Ids.CONFIRM_CHANGE, Messages.Ids.CONFIRM_CANCEL);
        assertThat(summary.body()).contains("sigue en pie");
        assertThat(statuses()).containsExactly("CONFIRMED", "HELD");                    // both exist: nothing lost yet

        Sent done = press(Messages.Ids.CONFIRM_YES);
        assertThat(done.body()).contains("Tu cita anterior quedó cancelada").contains("confirmada");
        assertThat(statuses()).containsExactly("CANCELLED", "CONFIRMED");
    }

    @Test
    void abandoningTheMoveLeavesTheOriginalUntouched() {
        Long old = confirmedAppointment(ana, MONDAY, 0);
        say("mis citas");
        tap(Messages.Ids.appointment(old));
        press(Messages.Ids.MANAGE_RESCHEDULE);
        Sent summary = tap(tap(Messages.Ids.day(TUESDAY)).ids().getFirst());
        assertThat(summary.kind()).isEqualTo("BUTTONS");

        Sent reply = press(Messages.Ids.CONFIRM_CANCEL);

        assertThat(reply.body()).contains(Messages.Texts.RESCHEDULE_ABORTED);
        assertThat(statuses()).containsExactly("CONFIRMED", "EXPIRED");
    }

    @Test
    void theNewTimeCannotOverlapTheOldOne() {
        Long old = confirmedAppointment(ana, MONDAY, 2);
        Instant oldStart = jdbc.queryForObject("select starts_at from appointment where appointment_id = ?", java.sql.Timestamp.class, old).toInstant();
        say("mis citas");
        tap(Messages.Ids.appointment(old));
        press(Messages.Ids.MANAGE_RESCHEDULE);

        Sent slots = tap(Messages.Ids.day(MONDAY));

        assertThat(slots.ids()).doesNotContain(Messages.Ids.slot(oldStart));
    }

    @Test
    void theAppointmentBeingMovedDoesNotCountAgainstTheLimitOfTwo() {
        confirmedAppointment(ana, MONDAY, 0);
        Long second = confirmedAppointment(ana, MONDAY, 6);
        assertThat(say("hola").kind()).isEqualTo("LIST");
        // at the limit: a NEW booking is refused...
        tap("svc:HAIRCUT");
        Sent refused = tap(Messages.Ids.day(TUESDAY));
        Sent limit = tap(refused.ids().getFirst());
        assertThat(limit.body()).contains("Ya tienes 2 citas activas");

        // ...but moving one of the two works
        say("mis citas");
        tap(Messages.Ids.appointment(second));
        press(Messages.Ids.MANAGE_RESCHEDULE);
        Sent summary = tap(tap(Messages.Ids.day(TUESDAY)).ids().getFirst());
        assertThat(summary.ids()).contains(Messages.Ids.CONFIRM_YES);
        press(Messages.Ids.CONFIRM_YES);
        assertThat(statuses()).containsExactly("CONFIRMED", "CANCELLED", "CONFIRMED");
    }

    @Test
    void ifTheOldAppointmentWasCancelledByTheShopMeanwhileNothingIsConfirmed() {
        Long old = confirmedAppointment(ana, MONDAY, 0);
        say("mis citas");
        tap(Messages.Ids.appointment(old));
        press(Messages.Ids.MANAGE_RESCHEDULE);
        tap(tap(Messages.Ids.day(TUESDAY)).ids().getFirst());
        booking.cancel(old, null, clock.now);                  // the shop cancels while the customer decides

        Sent reply = press(Messages.Ids.CONFIRM_YES);

        assertThat(reply.body()).contains(Messages.Texts.APPOINTMENT_GONE);
        assertThat(statuses()).as("the new time was not confirmed, the hold was released").containsExactly("CANCELLED", "EXPIRED");
    }

    @Test
    void theSwapIsOneTransactionAndAWrongServiceChangesNothing() {
        Long old = confirmedAppointment(ana, MONDAY, 0);
        Instant start = availability.getSlots("BEARD", TUESDAY, ConversationFlowTest.START).getFirst().startsAt();
        Long beardHold = booking.createHold(ana.getId(), "BEARD", start, null, ConversationFlowTest.START, old).getId();

        assertThatThrownBy(() -> booking.reschedule(old, beardHold, ana.getId(), ConversationFlowTest.START)).isInstanceOf(InvalidStatusTransitionException.class);

        assertThat(statuses()).containsExactly("CONFIRMED", "HELD");
    }

    @Test
    void movingTooCloseToTheAppointmentIsRefusedAtConfirmation() {
        Long old = confirmedAppointment(ana, MONDAY, 0);
        say("mis citas");
        tap(Messages.Ids.appointment(old));
        press(Messages.Ids.MANAGE_RESCHEDULE);
        tap(tap(Messages.Ids.day(TUESDAY)).ids().getFirst());
        Instant oldStart = jdbc.queryForObject("select starts_at from appointment where appointment_id = ?", java.sql.Timestamp.class, old).toInstant();
        Long hold = jdbc.queryForObject("select appointment_id from appointment where status = 'HELD'", Long.class);

        // the confirmation arrives when the old appointment is already inside the cut-off
        assertThatThrownBy(() -> booking.reschedule(old, hold, ana.getId(), oldStart.minusSeconds(3600))).isInstanceOf(ChangeTooLateException.class);

        assertThat(statuses()).as("nothing changed").containsExactly("CONFIRMED", "HELD");
    }
}
