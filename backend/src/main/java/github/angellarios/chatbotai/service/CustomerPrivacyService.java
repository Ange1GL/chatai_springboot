package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.exception.CustomerHasActiveAppointmentsException;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.ConversationMessageRepository;
import github.angellarios.chatbotai.repository.ConversationRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.util.PhoneNumbers;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * LFPDPPP: removal of a customer's personal data, on request or after long inactivity. The customer row stays (the
 * appointment history and the books need it) but loses the name and the phone number; the chat history is deleted and the
 * name written on past appointments is replaced. It is one transaction, and repeating it changes nothing.
 *
 * <p>What it deliberately does NOT touch: the blacklist (a blocked number stays blocked, RN-38, and the admin can remove the
 * entry), and the AI usage rows (token counts, no personal data).
 */
@Service
public class CustomerPrivacyService {

    public static final String ANONYMOUS_NAME = "Cliente eliminado";
    public static final String PLACEHOLDER_PREFIX = "deleted-";

    private static final Logger log = LoggerFactory.getLogger(CustomerPrivacyService.class);

    private final CustomerRepository customers;
    private final AppointmentRepository appointments;
    private final ConversationRepository conversations;
    private final ConversationMessageRepository messages;
    private final Clock clock;

    public CustomerPrivacyService(CustomerRepository customers, AppointmentRepository appointments, ConversationRepository conversations,
                                  ConversationMessageRepository messages, Clock clock) {
        this.customers = customers;
        this.appointments = appointments;
        this.conversations = conversations;
        this.messages = messages;
        this.clock = clock;
    }

    /** Throws {@link CustomerHasActiveAppointmentsException} while the customer has an appointment to attend. */
    @Transactional
    public void anonymize(Long customerId) {
        CustomerEntity customer = customers.findById(customerId).orElseThrow(() -> new ResourceNotFoundException("Customer"));
        if (customer.getWaNumber().startsWith(PLACEHOLDER_PREFIX)) {
            return;                                     // already done
        }
        if (appointments.hasActive(customerId, clock.instant())) {
            throw new CustomerHasActiveAppointmentsException();
        }
        String masked = PhoneNumbers.mask(customer.getWaNumber());
        messages.deleteAllOfCustomer(customerId);
        conversations.reset(customerId);
        appointments.anonymizeName(customerId, ANONYMOUS_NAME);
        customers.anonymize(customerId, ANONYMOUS_NAME, PLACEHOLDER_PREFIX + customerId);
        log.info("Customer {} anonymized (was {})", customerId, masked);
    }
}
