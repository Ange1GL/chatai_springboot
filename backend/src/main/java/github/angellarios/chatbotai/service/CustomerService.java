package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.util.PhoneNumbers;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerService {

    private final CustomerRepository customers;

    public CustomerService(CustomerRepository customers) {
        this.customers = customers;
    }

    /**
     * RN-07, RN-08: a customer is identified by the number the webhook sends; the name comes from the WhatsApp
     * profile. The number is stored as WhatsApp sent it (it is also where replies go), but a Mexican customer who
     * appears as {@code 52...} and later as {@code 521...} is the same person, so the lookup tries both forms. A name
     * the customer gave in the chat is never overwritten by the profile name: it is only filled in while empty.
     */
    @Transactional
    public CustomerEntity upsertFromWhatsApp(String waNumber, String profileName) {
        String name = profileName == null || profileName.isBlank() ? null : profileName.trim();
        Optional<CustomerEntity> existing = find(waNumber);
        if (existing.isEmpty()) {
            // ON CONFLICT DO NOTHING: two first messages from a new number arriving together cannot clash
            customers.insertIfMissing(waNumber, name);
            existing = find(waNumber);
        }
        CustomerEntity customer = existing.orElseThrow(() -> new IllegalStateException("customer could not be created"));
        if (name != null && (customer.getName() == null || customer.getName().isBlank())) {
            customer.setName(name);
            customer = customers.save(customer);
        }
        return customer;
    }

    /** RN-08: records a name the customer typed in the chat. */
    @Transactional
    public Optional<CustomerEntity> setName(Long customerId, String name) {
        return customers.findById(customerId).map(c -> {
            c.setName(name);
            return customers.save(c);
        });
    }

    private Optional<CustomerEntity> find(String waNumber) {
        Set<String> forms = new LinkedHashSet<>();
        forms.add(waNumber);
        PhoneNumbers.canonical(waNumber).ifPresent(canonical -> forms.addAll(PhoneNumbers.variants(canonical)));
        return customers.findFirstByWaNumberIn(forms);
    }
}
