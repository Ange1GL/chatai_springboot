package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.exception.CustomerHasActiveAppointmentsException;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.CustomerRepository;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * LFPDPPP: personal data is kept only as long as it is needed (retention) and is erased on request (anonymize), without
 * touching what the shop must keep: the appointment history, the blacklist, and the token counts.
 */
@Import(ConversationFlowTest.TestClockConfig.class)
class RetentionAndPrivacyTest extends ApiTestSupport {

    static final LocalDate MONDAY = LocalDate.parse("2026-11-30");

    @Autowired
    RetentionService retention;
    @Autowired
    CustomerPrivacyService privacy;
    @Autowired
    BookingService booking;
    @Autowired
    AvailabilityService availability;
    @Autowired
    CustomerRepository customers;
    @Autowired
    ConversationFlowTest.MutableClock clock;

    String admin;

    @BeforeEach
    void setUp() throws Exception {
        resetShop();
        jdbc.execute("truncate table blocked_customer, processed_message, job restart identity cascade");
        clock.now = Instant.now();                       // tokens are issued with the test clock but checked against the real one
        createUser(UserRole.ADMIN, "owner@example.com");
        admin = bearer(login("owner@example.com").accessToken());
        clock.now = ConversationFlowTest.START;
    }

    CustomerEntity customer(String number, String name) {
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber(number);
        c.setName(name);
        return customers.saveAndFlush(c);
    }

    Long confirmed(CustomerEntity who, int index) {
        Instant start = availability.getSlots("HAIRCUT", MONDAY, ConversationFlowTest.START).get(index).startsAt();
        Long id = booking.createHold(who.getId(), "HAIRCUT", start, null, ConversationFlowTest.START).getId();
        booking.confirm(id, who.getId(), ConversationFlowTest.START);
        return id;
    }

    /** A conversation with two messages and one AI usage row. */
    Long conversationOf(CustomerEntity who) {
        jdbc.update("insert into conversation (customer_id, step, last_message_at) values (?, 'SELECTING_DAY', ?)", who.getId(), java.sql.Timestamp.from(ConversationFlowTest.START));
        Long id = jdbc.queryForObject("select conversation_id from conversation where customer_id = ?", Long.class, who.getId());
        jdbc.update("insert into conversation_message (conversation_id, direction, body) values (?, 'IN', 'hola, soy Ana'), (?, 'OUT', 'Hola Ana')", id, id);
        jdbc.update("insert into ai_usage (conversation_id, model, input_tokens, output_tokens) values (?, 'm', 10, 5)", id);
        return id;
    }

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    // ---------------------------------------------------------------- retention

    @Test
    void theNightlyRunDeletesOnlyWhatIsPastItsRetentionTime() {
        // processed message ids (kept 14 days)
        jdbc.update("insert into processed_message (wa_message_id, received_at) values ('old', '2026-11-01T00:00:00Z'), ('new', '2026-11-26T00:00:00Z')");
        // jobs: failed for good (kept 30 days) and still pending (never touched)
        jdbc.update("insert into job (queue, payload, status, max_attempts, run_at, created_at) values "
                + "('q', '{}'::jsonb, 'FAILED', 3, now(), '2026-09-01T00:00:00Z'), ('q', '{}'::jsonb, 'FAILED', 3, now(), '2026-11-20T00:00:00Z'), ('q', '{}'::jsonb, 'PENDING', 3, now(), '2026-01-01T00:00:00Z')");
        // chat history (kept 90 days) and login records (kept 365 days)
        Long conversation = conversationOf(customer("5215512345678", "Ana"));
        jdbc.update("update conversation_message set created_at = '2026-01-01T00:00:00Z' where direction = 'IN'");
        jdbc.update("insert into auth_audit_log (event, created_at) values ('LOGIN_FAILED', '2025-01-01T00:00:00Z'), ('LOGIN_FAILED', '2026-11-20T00:00:00Z')");
        int loginsBefore = count("auth_audit_log");

        RetentionService.Result result = retention.run(ConversationFlowTest.START);

        assertThat(result.processedMessages()).isEqualTo(1);
        assertThat(jdbc.queryForList("select wa_message_id from processed_message", String.class)).containsExactly("new");
        assertThat(result.failedJobs()).isEqualTo(1);
        assertThat(jdbc.queryForList("select status from job order by job_id", String.class)).containsExactly("FAILED", "PENDING");
        assertThat(result.conversationMessages()).isEqualTo(1);
        assertThat(jdbc.queryForList("select body from conversation_message where conversation_id = ?", String.class, conversation)).containsExactly("Hola Ana");
        assertThat(result.authAudit()).isEqualTo(1);
        assertThat(count("auth_audit_log")).isEqualTo(loginsBefore - 1);
    }

    @Test
    void runningItTwiceChangesNothingTheSecondTime() {
        jdbc.update("insert into processed_message (wa_message_id, received_at) values ('old', '2026-11-01T00:00:00Z')");
        retention.run(ConversationFlowTest.START);
        RetentionService.Result second = retention.run(ConversationFlowTest.START);
        assertThat(second).isEqualTo(new RetentionService.Result(0, 0, 0, 0, 0));
    }

    @Test
    void aCustomerWhoHasBeenSilentForTwoYearsIsAnonymizedButNotOneWithAnAppointmentToAttendOrRecentNews() {
        CustomerEntity silent = customer("5215510000001", "Silenciosa");
        jdbc.update("update customer set created_at = '2020-01-01T00:00:00Z' where customer_id = ?", silent.getId());
        CustomerEntity recent = customer("5215510000002", "Reciente");
        conversationOf(recent);                                                // last message: START
        CustomerEntity waiting = customer("5215510000003", "Con cita");
        jdbc.update("update customer set created_at = '2020-01-01T00:00:00Z' where customer_id = ?", waiting.getId());
        confirmed(waiting, 0);

        RetentionService.Result result = retention.run(ConversationFlowTest.START);

        assertThat(result.customersAnonymized()).isEqualTo(1);
        assertThat(jdbc.queryForList("select name from customer order by customer_id", String.class))
                .containsExactly(CustomerPrivacyService.ANONYMOUS_NAME, "Reciente", "Con cita");
    }

    // ---------------------------------------------------------------- anonymize on request

    @Test
    void theNameTheNumberAndTheChatAreErasedButTheHistoryAndTheCountsStay() throws Exception {
        CustomerEntity ana = customer("5215512345678", "Ana López");
        Long conversation = conversationOf(ana);
        Long appointment = confirmed(ana, 0);
        booking.cancel(appointment, null, ConversationFlowTest.START);          // nothing left to attend
        jdbc.update("update appointment set cancel_reason = 'PERSONAL', cancel_note = 'Se fue de viaje' where appointment_id = ?", appointment);
        jdbc.update("insert into blocked_customer (wa_number, reason, customer_id) values ('525512345678', 'abuso', ?)", ana.getId());

        mvc.perform(post("/admin/customers/" + ana.getId() + "/anonymize").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(CustomerPrivacyService.ANONYMOUS_NAME))
                .andExpect(jsonPath("$.phone").value("deleted-" + ana.getId()))
                .andExpect(jsonPath("$.recentAppointments[0].customerName").value(CustomerPrivacyService.ANONYMOUS_NAME));

        assertThat(count("conversation_message")).isZero();
        assertThat(jdbc.queryForMap("select step, selected_service_id, failed_attempts from conversation where conversation_id = ?", conversation))
                .containsEntry("step", "IDLE").containsEntry("selected_service_id", null);
        assertThat(count("ai_usage")).as("token counts hold no personal data").isEqualTo(1);
        assertThat(count("appointment")).as("the appointment history stays, without the name").isEqualTo(1);
        assertThat(jdbc.queryForObject("select customer_name_snapshot from appointment", String.class)).isEqualTo(CustomerPrivacyService.ANONYMOUS_NAME);
        assertThat(jdbc.queryForObject("select cancel_note from appointment", String.class)).as("the shop's note is personal data").isNull();
        assertThat(jdbc.queryForObject("select cancel_reason from appointment", String.class)).as("the reason alone is not").isEqualTo("PERSONAL");
        assertThat(jdbc.queryForObject("select count(*) from blocked_customer where removed_at is null", Integer.class)).as("a blocked number stays blocked").isEqualTo(1);
    }

    @Test
    void repeatingItIsHarmlessAndTheNumberCanBeUsedByANewCustomerAfterwards() throws Exception {
        CustomerEntity ana = customer("5215512345678", "Ana");
        mvc.perform(post("/admin/customers/" + ana.getId() + "/anonymize").header("Authorization", admin)).andExpect(status().isOk());
        mvc.perform(post("/admin/customers/" + ana.getId() + "/anonymize").header("Authorization", admin)).andExpect(status().isOk());

        CustomerEntity again = customer("5215512345678", "Ana otra vez");        // the unique number is free again
        assertThat(again.getId()).isNotEqualTo(ana.getId());
    }

    @Test
    void aCustomerWithAnAppointmentToAttendCannotBeErased() throws Exception {
        CustomerEntity ana = customer("5215512345678", "Ana");
        confirmed(ana, 0);

        mvc.perform(post("/admin/customers/" + ana.getId() + "/anonymize").header("Authorization", admin)).andExpect(status().isConflict());
        assertThatThrownBy(() -> privacy.anonymize(ana.getId())).isInstanceOf(CustomerHasActiveAppointmentsException.class);
        assertThat(customers.findById(ana.getId()).orElseThrow().getName()).isEqualTo("Ana");
    }

    @Test
    void anUnknownCustomerIsNotFoundAndAnonymousCallersAreRefused() throws Exception {
        mvc.perform(post("/admin/customers/999999/anonymize").header("Authorization", admin)).andExpect(status().isNotFound());
        mvc.perform(post("/admin/customers/1/anonymize")).andExpect(status().isUnauthorized());
    }
}
