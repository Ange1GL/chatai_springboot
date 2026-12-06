package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.response.AdminCustomerResponse;
import github.angellarios.chatbotai.dto.response.CustomerOptionResponse;
import github.angellarios.chatbotai.dto.response.PageResponse;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.mapper.AppointmentMapper;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.repository.CustomerStatusCountRow;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RN-51: the owner's list of customers. A page costs three queries however many customers it has (customers,
 * appointment counts, blocked numbers). The blacklist reason is never exposed here (RN-40).
 */
@Service
public class AdminCustomerService {

    private static final int RECENT_APPOINTMENTS = 20;
    /** LIKE pattern of the number an anonymized customer is left with: they are history, not customers to list or pick. */
    private static final String ANONYMIZED_PATTERN = CustomerPrivacyService.PLACEHOLDER_PREFIX + "%";

    private final CustomerRepository customers;
    private final AppointmentRepository appointments;
    private final BlacklistService blacklist;
    private final AppointmentMapper appointmentMapper;

    public AdminCustomerService(CustomerRepository customers, AppointmentRepository appointments, BlacklistService blacklist, AppointmentMapper appointmentMapper) {
        this.customers = customers;
        this.appointments = appointments;
        this.blacklist = blacklist;
        this.appointmentMapper = appointmentMapper;
    }

    /**
     * Ordered by phone, keyset-paged: the cursor is the phone of the last item. Anonymized customers are left out. {@code q} is part of the name or the phone;
     * {@code %}, {@code _} and {@code !} in it are taken literally.
     */
    @Transactional(readOnly = true)
    public PageResponse<AdminCustomerResponse> list(int limit, String cursor, String q) {
        String pattern = likePattern(q);
        List<CustomerEntity> rows = cursor == null
                ? customers.findPage(pattern, ANONYMIZED_PATTERN, Limit.of(limit + 1))
                : customers.findPageAfter(pattern, ANONYMIZED_PATTERN, cursor, Limit.of(limit + 1));
        List<CustomerEntity> page = rows.subList(0, Math.min(limit, rows.size()));
        String next = rows.size() > limit ? page.getLast().getWaNumber() : null;

        Map<Long, Map<String, Long>> counts = countsFor(page);
        Set<String> blocked = blacklist.blockedAmong(page.stream().map(CustomerEntity::getWaNumber).toList());
        List<AdminCustomerResponse> items = page.stream()
                .map(c -> AdminCustomerResponse.summary(c.getId(), c.getName(), c.getWaNumber(), blocked.contains(c.getWaNumber()), counts.getOrDefault(c.getId(), Map.of()), c.getCreatedAt()))
                .toList();
        return new PageResponse<>(items, next);
    }

    /** The few customers a picker shows: part of the name or the phone, anonymized ones left out. One query. */
    @Transactional(readOnly = true)
    public List<CustomerOptionResponse> search(String q, int limit) {
        return customers.searchOptions(likePattern(q), ANONYMIZED_PATTERN, Limit.of(limit)).stream()
                .map(row -> new CustomerOptionResponse(row.getId(), row.getName(), row.getWaNumber()))
                .toList();
    }

    /** The customer with their latest 20 appointments. */
    @Transactional(readOnly = true)
    public AdminCustomerResponse get(Long id) {
        CustomerEntity c = customers.findById(id).orElseThrow(() -> new ResourceNotFoundException("Customer"));
        Map<String, Long> counts = countsFor(List.of(c)).getOrDefault(id, Map.of());
        boolean blocked = blacklist.isBlocked(c.getWaNumber());
        var recent = appointments.findRecentByCustomer(id, Limit.of(RECENT_APPOINTMENTS)).stream().map(appointmentMapper::toResponse).toList();
        return new AdminCustomerResponse(c.getId(), c.getName(), c.getWaNumber(), blocked, counts, c.getCreatedAt(), recent);
    }

    private Map<Long, Map<String, Long>> countsFor(List<CustomerEntity> page) {
        if (page.isEmpty()) {
            return Map.of();
        }
        Map<Long, Map<String, Long>> byCustomer = new HashMap<>();
        for (CustomerStatusCountRow row : appointments.countByCustomerAndStatus(page.stream().map(CustomerEntity::getId).toList())) {
            byCustomer.computeIfAbsent(row.getCustomerId(), k -> new TreeMap<>()).put(statusName(row.getStatus()), row.getTotal());
        }
        return byCustomer;
    }

    private static String statusName(AppointmentStatus status) {
        return status.name();
    }

    /** "%" for no search; otherwise a lowercase contains-pattern with LIKE's special characters escaped with '!'. */
    static String likePattern(String q) {
        if (q == null || q.isBlank()) {
            return "%";
        }
        String escaped = q.trim().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + escaped + "%";
    }
}
