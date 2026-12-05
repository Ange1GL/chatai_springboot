package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.WhatsAppTestSupport;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** RN-06..08, RN-13, RN-25, RN-41, RN-54: what Meta's webhook does with a message. */
class WhatsAppWebhookTest extends WhatsAppTestSupport {

    @Autowired
    CustomerRepository customers;

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    // ------------------------------------------------------------------ the handshake

    @Test
    void theHandshakeEchoesTheChallengeWhenTheTokenMatches() throws Exception {
        mvc.perform(get("/webhooks/whatsapp").param("hub.mode", "subscribe").param("hub.verify_token", VERIFY_TOKEN).param("hub.challenge", "1158201444"))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN)).andExpect(content().string("1158201444"));
    }

    @Test
    void theHandshakeRefusesAnythingElse() throws Exception {
        mvc.perform(get("/webhooks/whatsapp").param("hub.mode", "subscribe").param("hub.verify_token", "wrong-token-0123456789").param("hub.challenge", "1")).andExpect(status().isForbidden());
        mvc.perform(get("/webhooks/whatsapp").param("hub.mode", "unsubscribe").param("hub.verify_token", VERIFY_TOKEN).param("hub.challenge", "1")).andExpect(status().isForbidden());
        mvc.perform(get("/webhooks/whatsapp").param("hub.mode", "subscribe").param("hub.verify_token", VERIFY_TOKEN)).andExpect(status().isForbidden());
        mvc.perform(get("/webhooks/whatsapp").param("hub.mode", "subscribe").param("hub.challenge", "1")).andExpect(status().isForbidden());
        mvc.perform(get("/webhooks/whatsapp")).andExpect(status().isForbidden());
        // the app secret is a different secret and must not pass as the verify token
        mvc.perform(get("/webhooks/whatsapp").param("hub.mode", "subscribe").param("hub.verify_token", APP_SECRET).param("hub.challenge", "1")).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ the settings (environment variables)

    @Test
    void theWhatsAppSettingsEndpointIsGoneBecauseTheValuesComeFromTheEnvironment() throws Exception {
        mvc.perform(get("/admin/settings/whatsapp").header("Authorization", superadmin)).andExpect(status().isNotFound());   // not a route any more (a missing route is a 404 for a signed-in user)
    }

    @Test
    void theSecretsOfTheSettingsNeverShowInTheirToString(@org.springframework.beans.factory.annotation.Autowired github.angellarios.chatbotai.config.WhatsAppProperties webhookSettings,
                                                         @org.springframework.beans.factory.annotation.Autowired github.angellarios.chatbotai.config.WhatsAppCloudProperties cloudSettings) {
        String shown = webhookSettings + " " + cloudSettings;
        assertThat(shown).doesNotContain(VERIFY_TOKEN).doesNotContain(APP_SECRET).doesNotContain(ACCESS_TOKEN).contains(PHONE_NUMBER_ID);
        assertThat(cloudSettings.senderEnabled()).isTrue();
        assertThat(cloudSettings.apiVersion()).isEqualTo("v26.0");          // from application.yaml
        assertThat(cloudSettings.baseUrl()).isEqualTo("https://graph.facebook.com");
    }

    // ------------------------------------------------------------------ the signature (RN-54)

    @Test
    void aBadMissingOrForeignSignatureIsRefusedAndNothingIsProcessed() throws Exception {
        String body = webhook(text("wamid.1", "5215512345678", "hola"));
        assertThat(deliver(body, "sha256=" + "0".repeat(64)).getResponse().getStatus()).isEqualTo(403);
        assertThat(deliver(body, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(deliver(body, github.angellarios.chatbotai.security.WebhookSignatures.compute(body.getBytes(), "another-secret-0123456789")).getResponse().getStatus()).isEqualTo(403);
        assertThat(deliver(body, "garbage").getResponse().getStatus()).isEqualTo(403);
        // the body changed after it was signed
        String signed = github.angellarios.chatbotai.security.WebhookSignatures.compute(body.getBytes(), APP_SECRET);
        assertThat(deliver(body.replace("hola", "adios"), signed).getResponse().getStatus()).isEqualTo(403);
        mvc.perform(post("/webhooks/whatsapp")).andExpect(status().isForbidden()); // no body at all

        verifyNoInteractions(conversation);
        assertThat(count("select count(*) from processed_message")).isZero();
        assertThat(count("select count(*) from customer")).isZero();
    }

    @Test
    void aSignedWebhookIsAcknowledgedFastWithOk() throws Exception {
        mvc.perform(post("/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("X-Hub-Signature-256", github.angellarios.chatbotai.security.WebhookSignatures.compute("{}".getBytes(), APP_SECRET)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void aSignedBodyThatIsNotUnderstoodIsAcknowledgedAndIgnored() throws Exception {
        String junk = "this is not json";
        assertThat(deliver(junk).getResponse().getStatus()).isEqualTo(200);
        verifyNoInteractions(conversation);
    }

    // ------------------------------------------------------------------ messages (RN-07, RN-08, RN-13)

    @Test
    void aTextMessageCreatesTheCustomerFromTheNumberAndProfileNameAndReachesTheConversation() throws Exception {
        assertThat(deliver(webhook(text("wamid.1", "5215512345678", "hola"))).getResponse().getStatus()).isEqualTo(200);

        CustomerEntity customer = customers.findAll().getFirst();
        assertThat(customer.getWaNumber()).isEqualTo("+525512345678");   // stored as +52 and 10 digits, without the 1 WhatsApp adds
        assertThat(customer.getName()).isEqualTo("Ana López");
        ArgumentCaptor<IncomingMessage> captured = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(conversation).handle(captured.capture(), org.mockito.ArgumentMatchers.argThat(c -> c.getId().equals(customer.getId())));
        assertThat(captured.getValue().kind()).isEqualTo(IncomingMessage.Kind.TEXT);
        assertThat(captured.getValue().text()).isEqualTo("hola");
        assertThat(captured.getValue().waMessageId()).isEqualTo("wamid.1");
    }

    @Test
    void buttonAndListTapsArriveWithTheirIds() throws Exception {
        deliver(webhook(
                "{\"id\":\"wamid.2\",\"from\":\"5215512345678\",\"type\":\"interactive\",\"interactive\":{\"type\":\"button_reply\",\"button_reply\":{\"id\":\"confirm\",\"title\":\"Confirmar\"}}}",
                "{\"id\":\"wamid.3\",\"from\":\"5215512345678\",\"type\":\"interactive\",\"interactive\":{\"type\":\"list_reply\",\"list_reply\":{\"id\":\"slot_1\",\"title\":\"10:00\"}}}"));
        ArgumentCaptor<IncomingMessage> captured = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(conversation, org.mockito.Mockito.times(2)).handle(captured.capture(), any());
        assertThat(captured.getAllValues()).extracting(IncomingMessage::kind).containsExactly(IncomingMessage.Kind.BUTTON, IncomingMessage.Kind.LIST);
        assertThat(captured.getAllValues()).extracting(IncomingMessage::replyId).containsExactly("confirm", "slot_1");
    }

    @Test
    void unsupportedTypesReachTheConversationAsOther() throws Exception {
        deliver(webhook("{\"id\":\"wamid.4\",\"from\":\"5215512345678\",\"type\":\"image\",\"image\":{\"id\":\"m1\"}}"));
        ArgumentCaptor<IncomingMessage> captured = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(conversation).handle(captured.capture(), any());
        assertThat(captured.getValue().kind()).isEqualTo(IncomingMessage.Kind.OTHER);
    }

    @Test
    void theSameCustomerInAnotherFormOfTheNumberIsNotDuplicatedAndKeepsTheirOwnName() throws Exception {
        CustomerEntity existing = new CustomerEntity();
        existing.setWaNumber("525512345678");     // stored without the Mexican mobile marker
        existing.setName("Ana (la de siempre)");
        existing = customers.saveAndFlush(existing);

        deliver(webhook(text("wamid.5", "5215512345678", "hola")));   // arrives WITH the marker, profile name "Ana López"

        assertThat(customers.count()).isEqualTo(1);
        assertThat(customers.findById(existing.getId()).orElseThrow().getName()).isEqualTo("Ana (la de siempre)"); // never overwritten (RN-08)
        Long existingId = existing.getId();
        verify(conversation).handle(any(), org.mockito.ArgumentMatchers.argThat(c -> c.getId().equals(existingId)));
    }

    @Test
    void aMissingNameIsFilledInFromTheProfileButOnlyOnce() throws Exception {
        CustomerEntity nameless = new CustomerEntity();
        nameless.setWaNumber("5215512345678");
        customers.saveAndFlush(nameless);
        deliver(webhook(text("wamid.6", "5215512345678", "hola")));
        assertThat(customers.findAll().getFirst().getName()).isEqualTo("Ana López");
    }

    @Test
    void messagesForAnotherPhoneNumberOfTheSameAppAreIgnored() throws Exception {
        String other = webhook(text("wamid.7", "5215512345678", "hola")).replace("\"phone_number_id\":\"" + PHONE_NUMBER_ID + "\"", "\"phone_number_id\":\"999999\"");
        assertThat(deliver(other).getResponse().getStatus()).isEqualTo(200);
        verifyNoInteractions(conversation);
        assertThat(count("select count(*) from processed_message")).isZero();
    }

    @Test
    void deliveryReceiptsAreNotMessages() throws Exception {
        String statuses = "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":[{\"field\":\"messages\",\"value\":{\"metadata\":{\"phone_number_id\":\"" + PHONE_NUMBER_ID
                + "\"},\"statuses\":[{\"id\":\"wamid.out\",\"status\":\"delivered\"}]}}]}]}";
        assertThat(deliver(statuses).getResponse().getStatus()).isEqualTo(200);
        verifyNoInteractions(conversation);
    }

    // ------------------------------------------------------------------ idempotency (RN-25)

    @Test
    void theSameWebhookDeliveredTwiceIsProcessedOnce() throws Exception {
        String body = webhook(text("wamid.8", "5215512345678", "hola"));
        deliver(body);
        assertThat(deliver(body).getResponse().getStatus()).isEqualTo(200);       // still acknowledged
        verify(conversation, org.mockito.Mockito.times(1)).handle(any(), any());
        assertThat(count("select count(*) from processed_message")).isEqualTo(1);
    }

    @Test
    void tenSimultaneousDeliveriesOfTheSameMessageAreProcessedOnce() throws Exception {
        String body = webhook(text("wamid.9", "5215512345678", "hola"));
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    deliver(body);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        verify(conversation, org.mockito.Mockito.times(1)).handle(any(), any());
    }

    /** Load check: a burst of 120 different customers writing at once. Meta expects a fast 200, so the webhook only records and hands over. */
    @Test
    void aBurstOfManyCustomersIsAnsweredFastAndEveryMessageIsProcessedExactlyOnce() throws Exception {
        int messages = 120;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<long[]>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < messages; i++) {
                String body = webhook(text("wamid.burst" + i, "52155" + String.format("%08d", i), "hola " + i));
                futures.add(pool.submit(() -> {
                    start.await();
                    long begin = System.nanoTime();
                    int status = deliver(body).getResponse().getStatus();
                    return new long[]{status, (System.nanoTime() - begin) / 1_000_000};
                }));
            }
            start.countDown();
        }
        long slowest = 0;
        for (Future<long[]> future : futures) {
            long[] result = future.get();
            assertThat(result[0]).isEqualTo(200);
            slowest = Math.max(slowest, result[1]);
        }
        verify(conversation, org.mockito.Mockito.times(messages)).handle(any(), any());
        assertThat(count("select count(*) from processed_message where wa_message_id like 'wamid.burst%'")).isEqualTo(messages);
        assertThat(count("select count(*) from customer where wa_number like '+5255%'")).isEqualTo(messages);
        // generous on purpose (a shared CI runner): the point is "seconds, not a pile-up"
        assertThat(slowest).as("slowest answer in ms").isLessThan(5_000);
    }

    @Test
    void whenHandlingFailsTheAnswerIsAnErrorAndTheRedeliveryIsProcessedInsteadOfTakenForADuplicate() throws Exception {
        String body = webhook(text("wamid.10", "5215512345678", "hola"));
        doThrow(new IllegalStateException("database down")).doNothing().when(conversation).handle(any(), any());

        assertThat(deliver(body).getResponse().getStatus()).isEqualTo(500);        // Meta will deliver it again
        assertThat(count("select count(*) from processed_message")).isZero();      // the id was forgotten
        assertThat(deliver(body).getResponse().getStatus()).isEqualTo(200);        // the retry works
        verify(conversation, org.mockito.Mockito.times(2)).handle(any(), any());
        assertThat(count("select count(*) from processed_message")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ blocked numbers (RN-41, RN-42, RN-44)

    @Test
    void aBlockedNumberNeverReachesTheConversationAndGetsTheFixedMessageOnce() throws Exception {
        mvc.perform(json(post("/admin/blacklist").header("Authorization", superadmin), "{\"phone\":\"+5215512345678\",\"reason\":\"No se presentó\"}")).andExpect(status().isCreated());

        deliver(webhook(text("wamid.11", "5215512345678", "quiero una cita")));
        deliver(webhook(text("wamid.12", "5215512345678", "hola?")));

        verifyNoInteractions(conversation);
        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(whatsApp, org.mockito.Mockito.times(1)).sendText(eq("5215512345678"), sent.capture());   // the second message got silence (RN-44)
        assertThat(sent.getValue()).isEqualTo(shopService.get().blockedMessage()).doesNotContain("No se presentó").doesNotContainIgnoringCase("lista negra");
        assertThat(count("select count(*) from customer")).isZero();   // not even a customer is created for a blocked number
    }

    @Test
    void anotherNumberIsNotAffectedByTheBlock() throws Exception {
        mvc.perform(json(post("/admin/blacklist").header("Authorization", superadmin), "{\"phone\":\"+5215512345678\",\"reason\":\"x\"}")).andExpect(status().isCreated());
        deliver(webhook(text("wamid.13", "5215598765432", "hola")));
        verify(conversation).handle(any(), any());
        verify(whatsApp, never()).sendText(any(), any());
    }

    // ------------------------------------------------------------------ rate limit (RN-26)

    @Test
    void aNumberSendingTooManyMessagesInAMinuteIsDroppedWithoutAReply() throws Exception {
        for (int i = 1; i <= 25; i++) {
            assertThat(deliver(webhook(text("wamid.flood" + i, "5215512345678", "spam"))).getResponse().getStatus()).isEqualTo(200);
        }
        verify(conversation, org.mockito.Mockito.times(20)).handle(any(), any());   // the limit is 20 per minute
        verify(whatsApp, never()).sendText(any(), any());                           // no reply, so two bots can never loop
        // another number is not affected
        deliver(webhook(text("wamid.other", "5215598765432", "hola")));
        verify(conversation, org.mockito.Mockito.times(21)).handle(any(), any());
    }
}

