package github.angellarios.chatbotai.service.whatsapp;

import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.service.CustomerService;
import github.angellarios.chatbotai.service.queue.JobHandler;
import github.angellarios.chatbotai.service.queue.Queues;
import org.springframework.stereotype.Component;

/** The slow part of an incoming message, outside the webhook request: find the customer, then hand over. */
@Component
public class WhatsAppIncomingJob implements JobHandler<IncomingMessage> {

    private final CustomerService customers;
    private final IncomingMessageHandler handler;

    public WhatsAppIncomingJob(CustomerService customers, IncomingMessageHandler handler) {
        this.customers = customers;
        this.handler = handler;
    }

    @Override
    public String queue() {
        return Queues.WHATSAPP_INCOMING;
    }

    @Override
    public Class<IncomingMessage> payloadType() {
        return IncomingMessage.class;
    }

    /** RN-07, RN-08: find or create the customer from the webhook number and profile name. */
    @Override
    public void handle(IncomingMessage message) {
        CustomerEntity customer = customers.upsertFromWhatsApp(message.from(), message.profileName());
        handler.handle(message, customer);
    }
}
