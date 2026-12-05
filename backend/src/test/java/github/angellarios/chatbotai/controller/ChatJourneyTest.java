package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.client.whatsapp.ListRow;
import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.dto.request.BlockCustomerRequest;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.security.WebhookSignatures;
import github.angellarios.chatbotai.service.BlacklistService;
import github.angellarios.chatbotai.service.ConversationFlowTest;
import github.angellarios.chatbotai.service.ConversationFlowTest.MutableClock;
import github.angellarios.chatbotai.service.InboundRateLimiter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The whole chat from the outside, the way Meta would drive it: signed webhooks go in, the real conversation runs against the
 * real database, and WhatsApp is replaced by a recorder that keeps what the bot answered. Nothing in the chain is mocked
 * except the HTTP call to Meta. At the end the owner looks at the result through the admin API.
 */
@Import(ConversationFlowTest.TestClockConfig.class)
class ChatJourneyTest extends ApiTestSupport {

    private static final String APP_SECRET = "test-app-secret-0123456789";
    private static final String PHONE_NUMBER_ID = "1234567890";
    private static final String ANA = "5215512345678";
    private static final String LUIS = "5215598765432";
    private static final String TUESDAY = "2026-12-01";
    private static final String WEDNESDAY = "2026-12-02";

    /** What the bot answered: the kind (TEXT, BUTTONS, LIST), the body and the ids of the rows or buttons it offered. */
    private record Answer(String to, String kind, String body, List<String> ids, List<String> titles) {
    }

    @MockitoBean
    WhatsAppClient whatsApp;

    @Autowired
    MutableClock clock;
    @Autowired
    InboundRateLimiter rateLimiter;
    @Autowired
    BlacklistService blacklist;
    @Autowired
    AppointmentRepository appointments;

    private final List<Answer> answers = new CopyOnWriteArrayList<>();
    private final AtomicInteger messageIds = new AtomicInteger();
    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        resetShop();
        jdbc.execute("truncate table blocked_customer, processed_message, job restart identity cascade");
        rateLimiter.reset();
        clock.now = java.time.Instant.now();      // the tokens are issued with the test clock but checked against the real one
        answers.clear();
        doAnswer(i -> answers.add(new Answer(i.getArgument(0), "TEXT", i.getArgument(1), List.of(), List.of())))
                .when(whatsApp).sendText(any(), any());
        doAnswer(i -> {
            List<github.angellarios.chatbotai.client.whatsapp.ReplyButton> buttons = i.getArgument(2);
            return answers.add(new Answer(i.getArgument(0), "BUTTONS", i.getArgument(1),
                    buttons.stream().map(github.angellarios.chatbotai.client.whatsapp.ReplyButton::id).toList(),
                    buttons.stream().map(github.angellarios.chatbotai.client.whatsapp.ReplyButton::title).toList()));
        }).when(whatsApp).sendButtons(any(), any(), any());
        doAnswer(i -> {
            List<ListRow> rows = i.getArgument(3);
            return answers.add(new Answer(i.getArgument(0), "LIST", i.getArgument(1), rows.stream().map(ListRow::id).toList(),
                    rows.stream().map(ListRow::title).toList()));
        }).when(whatsApp).sendList(any(), any(), any(), any());
        createUser(UserRole.ADMIN, "owner@example.com");
        admin = bearer(login("owner@example.com").accessToken());
        clock.now = ConversationFlowTest.START;
    }

    // ---------------------------------------------------------------- driving the webhook

    private Answer send(String from, String name, String messageJson) throws Exception {
        int before = answers.size();
        String body = """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{"field":"messages","value":{
                  "messaging_product":"whatsapp","metadata":{"display_phone_number":"15550001111","phone_number_id":"%s"},
                  "contacts":[{"profile":{"name":"%s"},"wa_id":"%s"}],
                  "messages":[%s]}}]}]}
                """.formatted(PHONE_NUMBER_ID, name, from, messageJson);
        var request = post("/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON).content(body.getBytes(StandardCharsets.UTF_8))
                .header("X-Hub-Signature-256", WebhookSignatures.compute(body.getBytes(StandardCharsets.UTF_8), APP_SECRET));
        assertThat(mvc.perform(request).andReturn().getResponse().getStatus()).as("Meta always gets a quick 200").isEqualTo(200);
        return answers.size() > before ? answers.getLast() : null;
    }

    private String nextId() {
        return "wamid." + messageIds.incrementAndGet();
    }

    private Answer say(String from, String name, String text) throws Exception {
        return send(from, name, "{\"id\":\"" + nextId() + "\",\"from\":\"" + from + "\",\"timestamp\":\"1795867200\",\"type\":\"text\",\"text\":{\"body\":\"" + text + "\"}}");
    }

    private Answer tap(String from, String name, String rowId) throws Exception {
        return send(from, name, "{\"id\":\"" + nextId() + "\",\"from\":\"" + from + "\",\"type\":\"interactive\",\"interactive\":{\"type\":\"list_reply\",\"list_reply\":{\"id\":\"" + rowId + "\",\"title\":\"x\"}}}");
    }

    private Answer press(String from, String name, String buttonId) throws Exception {
        return send(from, name, "{\"id\":\"" + nextId() + "\",\"from\":\"" + from + "\",\"type\":\"interactive\",\"interactive\":{\"type\":\"button_reply\",\"button_reply\":{\"id\":\"" + buttonId + "\",\"title\":\"x\"}}}");
    }

    private Answer say(String text) throws Exception {
        return say(ANA, "Ana López", text);
    }

    private Answer tap(String rowId) throws Exception {
        return tap(ANA, "Ana López", rowId);
    }

    private Answer press(String buttonId) throws Exception {
        return press(ANA, "Ana López", buttonId);
    }

    private String slotOf(String day, int hourUtc, int minute) {
        return "slot:%sT%02d:%02d:00Z".formatted(day, hourUtc, minute);
    }

    // ================================================================ the chat

    @Test
    void aNewCustomerBooksWithOnlyTapsAndTheOwnerSeesTheAppointment() throws Exception {
        Answer menu = say("hola");
        assertThat(menu.kind()).isEqualTo("LIST");
        assertThat(menu.to()).isEqualTo(ANA);
        assertThat(menu.ids()).containsExactly("svc:HAIRCUT", "svc:BEARD", "svc:COMBO");
        assertThat(menu.body()).contains("Ana");                           // greeted with the WhatsApp profile name

        assertThat(tap("svc:HAIRCUT").ids()).contains("day:" + TUESDAY);
        Answer slots = tap("day:" + TUESDAY);
        assertThat(slots.ids()).contains(slotOf(TUESDAY, 16, 0)).hasSizeLessThanOrEqualTo(10);   // 10:00 in Mexico City
        Answer summary = tap(slotOf(TUESDAY, 16, 0));
        assertThat(summary.kind()).isEqualTo("BUTTONS");
        assertThat(summary.body()).contains("Corte de cabello", "10:00 am", "$150");
        assertThat(press("confirm:yes").body()).contains("¡Listo, Ana!");

        var row = appointments.findAll().getFirst();
        assertThat(row.getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        mvc.perform(get("/admin/agenda").param("from", TUESDAY).param("to", TUESDAY).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.days[0].appointments[0].customerPhone").value("+525512345678"))
                .andExpect(jsonPath("$.days[0].appointments[0].status").value("CONFIRMED"));
    }

    @Test
    void aWholeBookingInOneSentenceAndATypedYes() throws Exception {
        Answer summary = say("Quiero un corte el martes a las 4 pm");
        assertThat(summary.kind()).isEqualTo("BUTTONS");
        assertThat(summary.body()).contains("Corte de cabello", "4:00 pm", "$150");
        assertThat(say("sí").body()).contains("¡Listo");
        assertThat(appointments.findAll()).hasSize(1).allMatch(a -> a.getStatus() == AppointmentStatus.CONFIRMED);
    }

    @Test
    void aTakenTimeOffersTheNearestOnesAndTheOtherCustomerGetsTheirOwnBooking() throws Exception {
        say("Quiero un corte el martes a las 4 pm");
        press("confirm:yes");                                               // Ana has 4 pm

        Answer busy = say(LUIS, "Luis", "quiero un corte el martes a las 4 pm");
        assertThat(busy.to()).isEqualTo(LUIS);
        assertThat(busy.kind()).isEqualTo("LIST");
        assertThat(busy.body()).containsIgnoringCase("ocupado");
        assertThat(busy.ids()).doesNotContain(slotOf(TUESDAY, 22, 0));      // 4 pm is Ana's
        assertThat(busy.ids().stream().filter(id -> id.startsWith("slot:"))).isNotEmpty();
    }

    @Test
    void thePartOfTheDayNarrowsTheTimes() throws Exception {
        say("quiero un corte el martes");
        Answer morning = say("en la mañana");
        assertThat(morning.titles()).anyMatch(t -> t.endsWith("am")).noneMatch(t -> t.endsWith("pm") && !t.startsWith("12"));
        Answer later = say("más tarde");
        assertThat(later.titles()).noneMatch(t -> t.endsWith("am"));
    }

    @Test
    void theSameMessageDeliveredTwiceIsAnsweredOnce() throws Exception {
        String message = "{\"id\":\"wamid.same\",\"from\":\"" + ANA + "\",\"type\":\"text\",\"text\":{\"body\":\"hola\"}}";
        send(ANA, "Ana López", message);
        send(ANA, "Ana López", message);
        assertThat(answers).hasSize(1);
    }

    @Test
    void aBlockedNumberGetsOnlyTheFixedMessage() throws Exception {
        mvc.perform(post("/admin/blacklist").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"+" + ANA + "\",\"reason\":\"no se presentó 3 veces\"}")).andExpect(status().isCreated());

        Answer reply = say("hola");
        assertThat(reply == null || reply.kind().equals("TEXT")).isTrue();
        assertThat(answers.stream().map(Answer::body)).noneMatch(b -> b.contains("no se presentó"));   // the reason is internal
        assertThat(appointments.findAll()).isEmpty();
    }

    @Test
    void aMessageThatIsNotTextStillGetsAnAnswerAndNothingBreaks() throws Exception {
        Answer reply = send(ANA, "Ana López", "{\"id\":\"" + nextId() + "\",\"from\":\"" + ANA + "\",\"type\":\"image\",\"image\":{\"id\":\"1\"}}");
        assertThat(reply).isNotNull();
        assertThat(reply.to()).isEqualTo(ANA);
    }

    @Test
    void aCustomerCannotHoldMoreThanTwoActiveAppointments() throws Exception {
        for (int i = 0; i < 2; i++) {
            say("hola");
            tap("svc:HAIRCUT");
            tap("day:" + (i == 0 ? TUESDAY : WEDNESDAY));
            tap(slotOf(i == 0 ? TUESDAY : WEDNESDAY, 16, 0));
            press("confirm:yes");
        }
        assertThat(appointments.findAll()).hasSize(2);

        Answer third = say("quiero un corte el viernes a las 5 pm");
        assertThat(third).isNotNull();
        assertThat(appointments.findAll().stream().filter(a -> a.getStatus() == AppointmentStatus.CONFIRMED)).hasSize(2);
        assertThat(appointments.findAll().stream().filter(a -> a.getStatus() == AppointmentStatus.HELD)).isEmpty();
    }

    @Test
    void theCustomerCancelsThroughTheChatAndTheOwnerSeesItFree() throws Exception {
        say("quiero un corte el martes a las 4 pm");
        press("confirm:yes");

        Answer mine = say("mis citas");
        assertThat(mine.ids().stream().filter(id -> id.startsWith("appt:"))).hasSize(1);
        Answer manage = tap(mine.ids().getFirst());
        assertThat(manage.ids()).contains("manage:cancel");
        Answer sure = press("manage:cancel");
        assertThat(sure.ids()).contains("cancel:yes");
        press("cancel:yes");

        assertThat(appointments.findAll().getFirst().getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
        mvc.perform(get("/admin/availability").param("service", "HAIRCUT").param("date", TUESDAY).header("Authorization", admin))
                .andExpect(status().isOk());
    }

    @Test
    void theOwnerCancelsAndTheCustomerIsNotMessagedButTheSlotIsFree() throws Exception {
        say("quiero un corte el martes a las 4 pm");
        press("confirm:yes");
        long id = appointments.findAll().getFirst().getId();
        int before = answers.size();

        mvc.perform(post("/admin/appointments/" + id + "/cancel").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"PERSONAL\",\"note\":\"Cerramos por una emergencia\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(answers).as("the shop's reason is internal and the customer is not messaged").hasSize(before);
        Answer other = say(LUIS, "Luis", "quiero un corte el martes a las 4 pm");
        assertThat(other.kind()).isEqualTo("BUTTONS");                      // 4 pm is free again
    }
}
