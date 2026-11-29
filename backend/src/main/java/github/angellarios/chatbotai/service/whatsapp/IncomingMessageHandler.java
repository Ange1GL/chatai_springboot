package github.angellarios.chatbotai.service.whatsapp;

import github.angellarios.chatbotai.model.CustomerEntity;

/**
 * Where a customer message goes once the customer is known. This is a real seam: the conversation (state machine,
 * AI) arrives in a later phase and replaces {@link LoggingIncomingMessageHandler}.
 */
public interface IncomingMessageHandler {

    void handle(IncomingMessage message, CustomerEntity customer);
}
