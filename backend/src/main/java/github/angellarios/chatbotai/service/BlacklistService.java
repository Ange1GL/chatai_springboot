package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.request.BlockCustomerRequest;
import github.angellarios.chatbotai.dto.response.BlockedEntryResponse;
import github.angellarios.chatbotai.dto.response.BlockedPageResponse;
import github.angellarios.chatbotai.exception.BadRequestException;
import github.angellarios.chatbotai.exception.ConflictException;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.mapper.BlacklistMapper;
import github.angellarios.chatbotai.model.BlacklistAction;
import github.angellarios.chatbotai.model.BlacklistAuditLogEntity;
import github.angellarios.chatbotai.model.BlockedCustomerEntity;
import github.angellarios.chatbotai.repository.BlacklistAuditLogRepository;
import github.angellarios.chatbotai.repository.BlockedCustomerRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import github.angellarios.chatbotai.util.PhoneNumbers;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-38..RN-45. Only the admin decides who is blocked; nothing here blocks anyone by itself. */
@Service
public class BlacklistService {

    private static final Logger log = LoggerFactory.getLogger(BlacklistService.class);
    /** RN-44: at most one notice per number per hour. */
    private static final Duration NOTICE_INTERVAL = Duration.ofHours(1);

    private final BlockedCustomerRepository blocked;
    private final BlacklistAuditLogRepository audit;
    private final CustomerRepository customers;
    private final ShopService shop;
    private final BlacklistMapper mapper;
    private final Clock clock;

    public BlacklistService(BlockedCustomerRepository blocked, BlacklistAuditLogRepository audit, CustomerRepository customers,
                            ShopService shop, BlacklistMapper mapper, Clock clock) {
        this.blocked = blocked;
        this.audit = audit;
        this.customers = customers;
        this.shop = shop;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** RN-45: takes effect immediately. Nothing is cached. */
    @Transactional(readOnly = true)
    public boolean isBlocked(String waNumber) {
        return blocked.findByWaNumberAndRemovedAtIsNull(keyOf(waNumber)).isPresent();
    }

    /** Which of these customer numbers are blocked right now, in ONE query (for the admin's customer list). */
    @Transactional(readOnly = true)
    public java.util.Set<String> blockedAmong(java.util.Collection<String> waNumbers) {
        if (waNumbers.isEmpty()) {
            return java.util.Set.of();
        }
        java.util.Set<String> active = new java.util.HashSet<>(blocked.findActiveNumbers(waNumbers.stream().map(BlacklistService::keyOf).distinct().toList()));
        return waNumbers.stream().filter(n -> active.contains(keyOf(n))).collect(java.util.stream.Collectors.toSet());
    }

    @Transactional
    public IncomingCheck handleIncoming(String waNumber) {
        return handleIncoming(waNumber, clock.instant());
    }

    /**
     * RN-41: the FIRST thing the webhook asks for every message. When blocked, the caller must not call the AI
     * and must not show the catalog; it sends the message if there is one (RN-42). {@code BlockedSilent} means
     * a notice already went out within the hour (RN-44).
     */
    @Transactional
    public IncomingCheck handleIncoming(String waNumber, Instant now) {
        BlockedCustomerEntity entry = blocked.findByWaNumberAndRemovedAtIsNull(keyOf(waNumber)).orElse(null);
        if (entry == null) {
            return new IncomingCheck.NotBlocked();
        }
        if (blocked.claimNotice(entry.getId(), now, now.minus(NOTICE_INTERVAL)) == 0) {
            log.info("Message from a blocked number ignored: {}", PhoneNumbers.mask(entry.getWaNumber()));
            return new IncomingCheck.BlockedSilent();
        }
        // RN-42: the fixed text the admin can edit; it never mentions the reason or a "blacklist"
        return new IncomingCheck.BlockedReply(shop.get().blockedMessage());
    }

    /** RN-39, RN-40, RN-45: adds a number, links an existing customer, and audits who did it. */
    @Transactional
    public BlockedEntryResponse block(Long actorId, BlockCustomerRequest request) {
        String phone = PhoneNumbers.canonical(request.phone())
                .orElseThrow(() -> new BadRequestException("INVALID_PHONE", "Enter a valid phone number (8 to 15 digits)"));
        if (blocked.findByWaNumberAndRemovedAtIsNull(phone).isPresent()) {
            throw alreadyBlocked();
        }
        BlockedCustomerEntity entry = new BlockedCustomerEntity();
        entry.setWaNumber(phone);
        entry.setName(request.name() == null ? null : request.name().trim());
        entry.setReason(request.reason().trim());
        entry.setCustomerId(customers.findFirstByWaNumberIn(PhoneNumbers.variants(phone)).map(c -> c.getId()).orElse(null));
        BlockedCustomerEntity saved;
        try {
            saved = blocked.saveAndFlush(entry);
        } catch (DataIntegrityViolationException e) {
            throw alreadyBlocked(); // two requests for the same number at once: the unique index decides
        }
        record(saved.getId(), BlacklistAction.ADD, actorId, phone);
        return mapper.toResponse(saved);
    }

    @Transactional
    public void unblock(Long actorId, Long id) {
        unblock(actorId, id, clock.instant());
    }

    /** RN-45: removal is immediate and audited. The entry stays as history ({@code removed_at}). */
    @Transactional
    public void unblock(Long actorId, Long id, Instant now) {
        BlockedCustomerEntity entry = blocked.findByIdAndRemovedAtIsNull(id).orElseThrow(() -> new ResourceNotFoundException("Blocked number"));
        if (blocked.markRemoved(id, now) == 0) {
            throw new ResourceNotFoundException("Blocked number");
        }
        record(entry.getId(), BlacklistAction.REMOVE, actorId, entry.getWaNumber());
    }

    /** Active entries ordered by phone, keyset-paged: the cursor is the phone of the last item. */
    @Transactional(readOnly = true)
    public BlockedPageResponse list(int limit, String cursor) {
        List<BlockedCustomerEntity> rows = cursor == null
                ? blocked.findByRemovedAtIsNullOrderByWaNumberAsc(Limit.of(limit + 1))
                : blocked.findByRemovedAtIsNullAndWaNumberGreaterThanOrderByWaNumberAsc(cursor, Limit.of(limit + 1));
        List<BlockedCustomerEntity> page = rows.subList(0, Math.min(limit, rows.size()));
        String next = rows.size() > limit ? page.getLast().getWaNumber() : null;
        return new BlockedPageResponse(page.stream().map(mapper::toResponse).toList(), next);
    }

    private void record(Long blockedId, BlacklistAction action, Long actorId, String phone) {
        BlacklistAuditLogEntity row = new BlacklistAuditLogEntity();
        row.setBlockedCustomerId(blockedId);
        row.setAction(action);
        row.setActorUserId(actorId);
        row.setDetails(Map.of("phone", phone));
        audit.save(row);
    }

    private static ConflictException alreadyBlocked() {
        return new ConflictException("ALREADY_BLOCKED", "That number is already blocked");
    }

    /** Incoming and typed numbers meet in canonical form; an odd value is compared as it came. */
    private static String keyOf(String waNumber) {
        return PhoneNumbers.canonical(waNumber).orElse(waNumber);
    }
}
