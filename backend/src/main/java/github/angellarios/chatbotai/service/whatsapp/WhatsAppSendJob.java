package github.angellarios.chatbotai.service.whatsapp;

import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.service.queue.JobHandler;
import github.angellarios.chatbotai.service.queue.Queues;
import org.springframework.stereotype.Component;

/** Sends one reply. Retried on its own with a growing delay, so a flaky network never re-runs a conversation step. */
@Component
public class WhatsAppSendJob implements JobHandler<OutboundMessage> {

    private final WhatsAppClient client;

    public WhatsAppSendJob(WhatsAppClient client) {
        this.client = client;
    }

    @Override
    public String queue() {
        return Queues.WHATSAPP_SEND;
    }

    @Override
    public Class<OutboundMessage> payloadType() {
        return OutboundMessage.class;
    }

    @Override
    public int maxAttempts() {
        return 6;
    }

    @Override
    public void handle(OutboundMessage message) {
        switch (message.kind()) {
            case TEXT -> client.sendText(message.to(), message.body());
            case BUTTONS -> client.sendButtons(message.to(), message.body(), message.buttons());
            case LIST -> client.sendList(message.to(), message.body(), message.buttonLabel(), message.rows());
        }
    }
}
