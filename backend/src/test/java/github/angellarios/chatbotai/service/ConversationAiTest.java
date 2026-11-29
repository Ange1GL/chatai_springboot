package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.client.ai.AssistantAnswer;
import github.angellarios.chatbotai.client.ai.AssistantClient;
import github.angellarios.chatbotai.client.ai.AssistantRequest;
import github.angellarios.chatbotai.client.whatsapp.ListRow;
import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.service.assistant.AssistantTools;
import github.angellarios.chatbotai.service.conversation.Messages;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The AI inside the conversation, with the model replaced by a script that calls the real tools (real database, real
 * availability). It shows what the model CAN do (hold a slot, answer a question) and, above all, what it CANNOT: confirm,
 * invent a price or a time, reach another customer, or hold anything after the turn gave up.
 */
@Import(ConversationFlowTest.TestClockConfig.class)
@TestPropertySource(properties = "app.ai.enabled=true")
class ConversationAiTest extends ApiTestSupport {

    /** Free text the fixed rules cannot read: no service, no day, no time, no yes/no. */
    static final String UNREADABLE = "depende de como me vaya en el trabajo, algo temprano";
    static final String MONDAY = "2026-11-30";

    record Sent(String kind, String body, List<String> ids) {
    }

    @MockitoBean
    WhatsAppClient whatsApp;
    @MockitoBean
    AssistantClient model;

    @Autowired
    ConversationService conversation;
    @Autowired
    ConversationFlowTest.MutableClock clock;
    @Autowired
    CustomerRepository customers;

    final List<Sent> sent = new CopyOnWriteArrayList<>();
    final List<AssistantRequest> requests = new CopyOnWriteArrayList<>();
    final AtomicInteger messageIds = new AtomicInteger();
    CustomerEntity ana;

    @BeforeEach
    void setUp() {
        resetShop();
        jdbc.execute("truncate table blocked_customer, processed_message, job restart identity cascade");
        clock.now = ConversationFlowTest.START;
        sent.clear();
        requests.clear();
        doAnswer(i -> sent.add(new Sent("TEXT", i.getArgument(1), List.of()))).when(whatsApp).sendText(any(), any());
        doAnswer(i -> sent.add(new Sent("BUTTONS", i.getArgument(1), i.<List<ReplyButton>>getArgument(2).stream().map(ReplyButton::id).toList()))).when(whatsApp).sendButtons(any(), any(), any());
        doAnswer(i -> sent.add(new Sent("LIST", i.getArgument(1), i.<List<ListRow>>getArgument(3).stream().map(ListRow::id).toList()))).when(whatsApp).sendList(any(), any(), any(), any());
        when(model.available()).thenReturn(true);
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber("5215512345678");
        c.setName("Ana López");
        ana = customers.saveAndFlush(c);
    }

    /** The model, as a script: it receives the tools of the turn and returns the text it "writes". */
    private void script(Function<AssistantTools, String> behaviour) {
        doAnswer(invocation -> {
            AssistantRequest request = invocation.getArgument(0);
            requests.add(request);
            AssistantTools tools = (AssistantTools) request.tools().getFirst();
            return Optional.of(new AssistantAnswer(behaviour.apply(tools), 120, 30));
        }).when(model).ask(any());
    }

    private Sent send(IncomingMessage.Kind kind, String text, String replyId) {
        int before = sent.size();
        CustomerEntity fresh = customers.findById(ana.getId()).orElseThrow();
        conversation.handle(new IncomingMessage("wamid." + messageIds.incrementAndGet(), fresh.getWaNumber(), null, clock.instant().toString(), kind, text, replyId), fresh);
        assertThat(sent.size()).as("exactly one reply per turn").isEqualTo(before + 1);
        return sent.getLast();
    }

    private Sent say(String text) {
        return send(IncomingMessage.Kind.TEXT, text, null);
    }

    private Sent tap(String id) {
        return send(IncomingMessage.Kind.LIST, "x", id);
    }

    /** Greeting, then the haircut: the customer is now choosing a day. */
    private void reachDayStep() {
        say("hola");
        Sent days = tap("svc:HAIRCUT");
        assertThat(days.ids()).anyMatch(id -> id.startsWith(Messages.Ids.DAY_PREFIX));
    }

    private String firstSlotOf(AssistantTools tools) {
        return tools.getAvailableSlots("HAIRCUT", MONDAY).slots().getFirst().slotId();
    }

    private List<String> appointmentStatuses() {
        return jdbc.queryForList("select status from appointment", String.class);
    }

    // ---------------------------------------------------------------- what the model can do

    @Test
    void theModelCanHoldASlotButTheBackendWritesTheSummaryAndTheCustomerConfirms() {
        reachDayStep();
        script(tools -> {
            tools.getCatalog();
            tools.holdSlot("HAIRCUT", firstSlotOf(tools));
            return "¡Listo, ya agendé tu cita!";                   // a lie the customer must never see
        });

        Sent reply = say(UNREADABLE);

        assertThat(reply.kind()).isEqualTo("BUTTONS");
        assertThat(reply.ids()).containsExactly(Messages.Ids.CONFIRM_YES, Messages.Ids.CONFIRM_CHANGE, Messages.Ids.CONFIRM_CANCEL);
        assertThat(reply.body()).contains("Revisa tu cita").contains("pago es directamente en la barbería").doesNotContain("ya agendé");
        assertThat(appointmentStatuses()).containsExactly("HELD");          // held, NOT confirmed (RN-09)
        assertThat(jdbc.queryForObject("select count(*) from ai_usage", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForMap("select input_tokens, output_tokens from ai_usage")).containsEntry("input_tokens", 120).containsEntry("output_tokens", 30);

        // only the customer's button confirms
        Sent done = send(IncomingMessage.Kind.BUTTON, "x", Messages.Ids.CONFIRM_YES);
        assertThat(done.body()).contains("¡Listo, Ana!");
        assertThat(appointmentStatuses()).containsExactly("CONFIRMED");
    }

    @Test
    void aCheckedAnswerGoesInFrontOfTheSameQuestionAndTheFlowContinues() {
        reachDayStep();
        script(tools -> {
            tools.getCatalog();
            return "El corte de cabello cuesta $150.00. ¿Qué día te acomoda?";
        });

        Sent reply = say("oye y cuanto sale lo del pelo normal?? ahorita no se bien");

        assertThat(reply.kind()).isEqualTo("LIST");
        assertThat(reply.body()).startsWith("El corte de cabello cuesta $150.00.");
        assertThat(reply.ids()).anyMatch(id -> id.startsWith(Messages.Ids.DAY_PREFIX));   // still choosing a day
        assertThat(appointmentStatuses()).isEmpty();
        // the answer was not a miss: the next unreadable message still gets the one-line reminder, not the fixed menu
        script(tools -> "");
        assertThat(say(UNREADABLE).ids()).anyMatch(id -> id.startsWith(Messages.Ids.DAY_PREFIX));
    }

    // ---------------------------------------------------------------- what it cannot do

    @Test
    void aPriceNoToolReturnedIsDroppedAndTheRulesAnswerInstead() {
        reachDayStep();
        script(tools -> {
            tools.getCatalog();
            return "Hoy hay promoción: el corte cuesta $99.";
        });

        Sent reply = say(UNREADABLE);

        assertThat(reply.body()).doesNotContain("$99").contains(Messages.Texts.OFF_TOPIC);
    }

    @Test
    void aTimeNoToolReturnedIsDropped() {
        reachDayStep();
        script(tools -> "Claro, te espero a las 11:45 am.");
        assertThat(say(UNREADABLE).body()).doesNotContain("11:45").contains(Messages.Texts.OFF_TOPIC);
    }

    @Test
    void aClaimThatABookingIsDoneIsDropped() {
        reachDayStep();
        script(tools -> "Listo, tu cita quedó agendada para mañana.");
        assertThat(say(UNREADABLE).body()).doesNotContain("quedó agendada");
        assertThat(appointmentStatuses()).isEmpty();
    }

    @Test
    void notUnderstoodMeansTheFixedRulesAnswer() {
        reachDayStep();
        script(tools -> {
            tools.notUnderstood();
            return "Perdón, no puedo ayudarte con eso";
        });
        assertThat(say("cuéntame un chiste").body()).contains(Messages.Texts.OFF_TOPIC).doesNotContain("chiste");
    }

    @Test
    void aModelThatFailsOrIsTooSlowMeansTheFixedRulesAnswerAndNothingIsCharged() {
        reachDayStep();
        when(model.ask(any())).thenReturn(Optional.empty());
        assertThat(say(UNREADABLE).body()).contains(Messages.Texts.OFF_TOPIC);
        assertThat(jdbc.queryForObject("select count(*) from ai_usage", Integer.class)).isZero();
    }

    @Test
    void aSlotHeldByAModelThatThenTimedOutIsReleased() {
        reachDayStep();
        when(model.ask(any())).thenAnswer(invocation -> {
            AssistantRequest request = invocation.getArgument(0);
            AssistantTools tools = (AssistantTools) request.tools().getFirst();
            tools.holdSlot("HAIRCUT", firstSlotOf(tools));      // the model got as far as holding...
            return Optional.empty();                             // ...and the turn gave up
        });

        say(UNREADABLE);

        assertThat(appointmentStatuses()).doesNotContain("HELD");
    }

    @Test
    void afterTheTurnGaveUpALateToolCallHoldsNothing() {
        reachDayStep();
        List<AssistantTools> seen = new ArrayList<>();
        List<String> slot = new ArrayList<>();
        when(model.ask(any())).thenAnswer(invocation -> {
            AssistantTools tools = (AssistantTools) ((AssistantRequest) invocation.getArgument(0)).tools().getFirst();
            seen.add(tools);
            slot.add(firstSlotOf(tools));
            return Optional.empty();                             // the turn gives up with nothing held
        });

        say(UNREADABLE);
        var late = seen.getFirst().holdSlot("HAIRCUT", slot.getFirst());      // the model, still running, tries now

        assertThat(late.status()).isEqualTo("NO_DISPONIBLE");
        assertThat(appointmentStatuses()).isEmpty();
    }

    @Test
    void theToolsTakeNoCustomerNoPhoneAndRefuseWhatTheBackendWouldNotOffer() throws Exception {
        for (var method : AssistantTools.class.getDeclaredMethods()) {
            if (method.isAnnotationPresent(org.springframework.ai.tool.annotation.Tool.class)) {
                for (var parameter : method.getParameters()) {
                    assertThat(parameter.getType()).as(method.getName()).isEqualTo(String.class);
                    assertThat(parameter.isNamePresent() ? parameter.getName().toLowerCase() : "serviceCode").doesNotContain("phone", "customer", "number", "tel");
                }
            }
        }
        reachDayStep();
        script(tools -> {
            assertThat(tools.holdSlot("NOPE", "2026-11-30T16:00:00Z").status()).isEqualTo("SERVICIO_DESCONOCIDO");
            assertThat(tools.holdSlot("HAIRCUT", "mañana a las 4").status()).isEqualTo("SLOT_INVALIDO");
            assertThat(tools.holdSlot("HAIRCUT", "2026-11-30T16:07:00Z").status()).isEqualTo("SLOT_NO_DISPONIBLE");   // not on the grid
            assertThat(tools.getAvailableSlots("HAIRCUT", "2026-11-20").error()).isEqualTo("FECHA_FUERA_DE_RANGO");   // in the past
            assertThat(tools.getAvailableSlots("HAIRCUT", "2027-06-01").error()).isEqualTo("FECHA_FUERA_DE_RANGO");   // too far
            assertThat(tools.getAvailableSlots("HAIRCUT", "pasado mañana").error()).isEqualTo("FECHA_INVALIDA");
            assertThat(tools.getAvailableSlots("NOPE", MONDAY).error()).isEqualTo("SERVICIO_DESCONOCIDO");
            return "";
        });
        say(UNREADABLE);
        assertThat(appointmentStatuses()).isEmpty();
    }

    @Test
    void theAiIsNeverCalledForButtonsTheGreetingOrTheConfirmationStep() {
        say("hola");                                   // greeting: rules
        tap("svc:HAIRCUT");                            // list tap: rules
        verify(model, never()).ask(any());

        script(tools -> {
            tools.holdSlot("HAIRCUT", firstSlotOf(tools));
            return "";
        });
        say(UNREADABLE);                               // AI holds a slot; now at the confirmation step
        requests.clear();
        say("mmm, lo pienso un poco y te digo, quizá otro rato");   // free text at the confirmation step
        assertThat(requests).as("the confirmation step is buttons only").isEmpty();
    }

    @Test
    void whatTheModelReceivesHasNoNameNoPhoneNoEmail() {
        reachDayStep();
        script(tools -> "");
        say("soy Ana López, mi cel es 55 1234 5678 y mi correo ana@example.com, algo temprano");

        AssistantRequest request = requests.getFirst();
        assertThat(request.userText()).doesNotContain("Ana", "López", "1234 5678", "ana@example.com");
        assertThat(request.history()).allSatisfy(line -> assertThat(line.text()).doesNotContain("Ana", "López", "5215512345678"));
        assertThat(request.system()).doesNotContain("5215512345678").contains("Servicio elegido: Corte de cabello");
        assertThat(request.tools()).hasSize(1);
    }

    @Test
    void theDailyTokenBudgetStopsTheModel() {
        reachDayStep();
        Long conversationId = jdbc.queryForObject("select conversation_id from conversation", Long.class);
        jdbc.update("insert into ai_usage (conversation_id, model, input_tokens, output_tokens) values (?, 'x', 150000, 60000)", conversationId);
        script(tools -> "algo");

        assertThat(say(UNREADABLE).body()).contains(Messages.Texts.OFF_TOPIC);
        assertThat(requests).isEmpty();
    }
}
