package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.response.AdminCustomerResponse;
import github.angellarios.chatbotai.dto.response.CustomerOptionResponse;
import github.angellarios.chatbotai.dto.response.PageResponse;
import java.util.List;
import github.angellarios.chatbotai.service.AdminCustomerService;
import github.angellarios.chatbotai.service.CustomerPrivacyService;
import org.springframework.web.bind.annotation.PostMapping;
import github.angellarios.chatbotai.util.PhoneNumbers;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** RN-51: the owner's list of customers. Open to ADMIN and SUPERADMIN. */
@RestController
@RequestMapping("/admin/customers")
public class AdminCustomerController {

    private final AdminCustomerService customers;
    private final CustomerPrivacyService privacy;

    public AdminCustomerController(AdminCustomerService customers, CustomerPrivacyService privacy) {
        this.customers = customers;
        this.privacy = privacy;
    }

    @GetMapping
    public PageResponse<AdminCustomerResponse> list(
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @RequestParam(required = false) @Pattern(regexp = PhoneNumbers.CURSOR_REGEX, message = "Invalid cursor") String cursor,
            @RequestParam(required = false) @Size(max = 50) String q) {
        return customers.list(limit, cursor, q);
    }

    /** For pickers: at most {@code limit} customers (10 by default) whose name or phone contains {@code q}. */
    @GetMapping("/search")
    public List<CustomerOptionResponse> search(
            @RequestParam(required = false) @Size(max = 50) String q,
            @RequestParam(defaultValue = "10") @Min(1) @Max(20) int limit) {
        return customers.search(q, limit);
    }

    @GetMapping("/{id}")
    public AdminCustomerResponse get(@PathVariable Long id) {
        return customers.get(id);
    }

    /**
     * Data removal on the customer's request (LFPDPPP): the name, the number and the chat history are erased; the
     * appointment history stays without personal data. 409 while the customer has an appointment to attend. Repeating it is fine.
     */
    @PostMapping("/{id}/anonymize")
    public AdminCustomerResponse anonymize(@PathVariable Long id) {
        privacy.anonymize(id);
        return customers.get(id);
    }
}
