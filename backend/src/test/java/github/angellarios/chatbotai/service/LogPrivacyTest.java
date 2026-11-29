package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessage;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Logs without personal data: neither a customer's phone number, nor what they wrote, may appear in the logs, not even when
 * something fails (the paths that log the most). The shop owner's data protection duty (LFPDPPP) and the support team's
 * convenience both need this: logs are copied around.
 */
@ExtendWith(OutputCaptureExtension.class)
@Import(ConversationFlowTest.TestClockConfig.class)
class LogPrivacyTest extends ApiTestSupport {

    static final String PHONE = "5215512345678";
    static final String SECRET_TEXT = "mi tarjeta es 4111111111111111 y mi correo secreto@example.com";

    @MockitoBean
    WhatsAppClient whatsApp;
    @MockitoSpyBean
    BookingService booking;

    @Autowired
    ConversationService conversation;
    @Autowired
    CustomerRepository customers;
    @Autowired
    CustomerPrivacyService privacy;

    private CustomerEntity ana() {
        resetShop();
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber(PHONE);
        c.setName("Ana Secreta");
        return customers.saveAndFlush(c);
    }

    private void say(CustomerEntity who, String text) {
        conversation.handle(new IncomingMessage("wamid." + System.nanoTime(), who.getWaNumber(), null, Instant.now().toString(), IncomingMessage.Kind.TEXT, text, null), who);
    }

    @Test
    void aNormalConversationLogsNeitherThePhoneNorTheText(CapturedOutput output) {
        CustomerEntity ana = ana();
        say(ana, "hola");
        say(ana, SECRET_TEXT);
        say(ana, SECRET_TEXT);
        assertThat(output.getAll()).doesNotContain(PHONE, "4111111111111111", "secreto@example.com", "Ana Secreta");
    }

    @Test
    void aFailingStepLogsTheFailureButNotThePersonalData(CapturedOutput output) {
        CustomerEntity ana = ana();
        say(ana, "hola");
        doThrow(new IllegalStateException("boom")).when(booking).hasUpcoming(any(), any());
        say(ana, "hola otra vez");
        assertThat(output.getAll()).contains("Conversation step failed");
        assertThat(output.getAll()).doesNotContain(PHONE, "Ana Secreta");
    }

    @Test
    void erasingACustomerLogsOnlyAMaskedNumber(CapturedOutput output) {
        CustomerEntity ana = ana();
        privacy.anonymize(ana.getId());
        assertThat(output.getAll()).contains("anonymized").doesNotContain(PHONE, "Ana Secreta");
    }
}
