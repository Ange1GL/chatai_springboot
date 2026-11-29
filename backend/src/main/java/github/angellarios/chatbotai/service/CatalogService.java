package github.angellarios.chatbotai.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import github.angellarios.chatbotai.dto.request.CreateServiceRequest;
import github.angellarios.chatbotai.dto.request.UpdateServiceRequest;
import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import github.angellarios.chatbotai.dto.response.ServiceResponse;
import github.angellarios.chatbotai.exception.ConflictException;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.mapper.ServiceMapper;
import github.angellarios.chatbotai.model.ServiceEntity;
import github.angellarios.chatbotai.repository.ServiceRepository;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-01..05: the catalog. Customers see name and price only; the duration stays internal. */
@Service
public class CatalogService {

    private static final String KEY = "catalog";

    private final ServiceRepository repository;
    private final ServiceMapper mapper;
    private final Cache<String, List<CatalogItemResponse>> cache = Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(60)).maximumSize(1).build();

    public CatalogService(ServiceRepository repository, ServiceMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    /** Active services with name and price only (RN-01, RN-05). Cached briefly in memory. */
    @Transactional(readOnly = true)
    public List<CatalogItemResponse> listForCustomers() {
        List<CatalogItemResponse> cached = cache.getIfPresent(KEY);
        if (cached != null) {
            return cached;
        }
        List<CatalogItemResponse> items = repository.findByActiveTrueOrderByIdAsc().stream().map(mapper::toCatalogItem).toList();
        cache.put(KEY, items);
        return items;
    }

    public void clearCache() {
        cache.invalidateAll();
    }

    /** Internal lookup for booking (includes the duration). Never hand this entity to a controller or a customer. */
    @Transactional(readOnly = true)
    public Optional<ServiceEntity> findActiveByCode(String code) {
        return repository.findByCodeAndActiveTrue(code);
    }

    /** Internal lookup by id (includes the duration). Never hand this entity to a controller or a customer. */
    @Transactional(readOnly = true)
    public Optional<ServiceEntity> findById(Long id) {
        return repository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<ServiceResponse> listAll() {
        return repository.findAllByOrderByIdAsc().stream().map(mapper::toResponse).toList();
    }

    @Transactional
    public ServiceResponse create(CreateServiceRequest request) {
        if (repository.existsByCode(request.code())) {
            throw duplicateCode();
        }
        ServiceResponse created;
        try {
            created = mapper.toResponse(repository.saveAndFlush(mapper.toEntity(request)));
        } catch (DataIntegrityViolationException e) {
            throw duplicateCode(); // two requests with the same code at once: the unique constraint decides
        }
        cache.invalidateAll();
        return created;
    }

    /** RN-04: existing appointments keep their own snapshot, so changing a price here is safe. */
    @Transactional
    public ServiceResponse update(Long id, UpdateServiceRequest request) {
        ServiceEntity service = repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Service"));
        if (request.name() != null) service.setName(request.name().trim());
        if (request.priceCents() != null) service.setPriceCents(request.priceCents());
        if (request.currency() != null) service.setCurrency(request.currency());
        if (request.durationMinutes() != null) service.setDurationMinutes(request.durationMinutes().shortValue());
        if (request.active() != null) service.setActive(request.active());
        ServiceResponse updated = mapper.toResponse(repository.saveAndFlush(service));
        cache.invalidateAll();
        return updated;
    }

    private static ConflictException duplicateCode() {
        return new ConflictException("SERVICE_CODE_TAKEN", "A service with this code already exists");
    }
}

