package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.dto.request.BlockCustomerRequest;
import github.angellarios.chatbotai.dto.request.UpdateShopProfileRequest;
import github.angellarios.chatbotai.dto.response.BlockedEntryResponse;
import github.angellarios.chatbotai.exception.CustomerBlockedException;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.AppointmentRepository;
import github.angellarios.chatbotai.repository.CustomerRepository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** RN-41..RN-44: what happens when a blocked number writes, holds or confirms. */
class BlacklistServiceTest extends ApiTestSupport {

    static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z");

    @Autowired
    BlacklistService blacklist;
    @Autowired
    BookingService booking;
    @Autowired
    ShopService shop;
    @Autowired
    CustomerRepository customers;
    @Autowired
    AppointmentRepository appointments;

    UserEntity admin;
    CustomerEntity ana;

    @BeforeEach
    void setUp() {
        resetShop();
        jdbc.execute("truncate table blocked_customer restart identity cascade");
        admin = createUser(UserRole.ADMIN, "owner@example.com");
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber("5215512345678");
        c.setName("Ana");
        ana = customers.saveAndFlush(c);
    }

    BlockedEntryResponse block(String phone) {
        return blacklist.block(admin.getId(), new BlockCustomerRequest(phone, "Juan", "No se presentó"));
    }

    static Instant mx(String time) {
        return OffsetDateTime.parse("2026-12-01T" + time + ":00-06:00").toInstant();
    }

    // ------------------------------------------------------------------ the incoming check (RN-41, RN-42, RN-44)

    @Test
    void aNumberThatIsNotBlockedPassesThrough() {
        assertThat(blacklist.handleIncoming("5215512345678", NOW)).isInstanceOf(IncomingCheck.NotBlocked.class);
        assertThat(blacklist.isBlocked("5215512345678")).isFalse();
    }

    @Test
    void aBlockedNumberGetsTheFixedMessageOnceAnHourAndSilenceTheRest() {
        block("525512345678");
        IncomingCheck first = blacklist.handleIncoming("5215512345678", NOW);
        assertThat(first).isInstanceOfSatisfying(IncomingCheck.BlockedReply.class, r -> assertThat(r.message()).isEqualTo(shop.get().blockedMessage()));
        assertThat(blacklist.handleIncoming("5215512345678", NOW.plus(1, ChronoUnit.MINUTES))).isInstanceOf(IncomingCheck.BlockedSilent.class);
        assertThat(blacklist.handleIncoming("5215512345678", NOW.plus(59, ChronoUnit.MINUTES))).isInstanceOf(IncomingCheck.BlockedSilent.class);
        // after the hour the notice may go out again (RN-44)
        assertThat(blacklist.handleIncoming("5215512345678", NOW.plus(60, ChronoUnit.MINUTES))).isInstanceOf(IncomingCheck.BlockedReply.class);
    }

    @Test
    void theNumberIsRecognisedInEveryFormWhatsAppMaySendIt() {
        block("+52 55 1234 5678");
        assertThat(blacklist.isBlocked("5215512345678")).isTrue();
        assertThat(blacklist.isBlocked("525512345678")).isTrue();
        assertThat(blacklist.isBlocked("+52 1 55 1234 5678")).isTrue();
        assertThat(blacklist.isBlocked("525512345679")).isFalse();
    }

    @Test
    void theMessageNeverRevealsTheReasonOrTheWordBlacklist() {
        block("525512345678");
        IncomingCheck check = blacklist.handleIncoming("525512345678", NOW);
        String message = ((IncomingCheck.BlockedReply) check).message().toLowerCase();
        assertThat(message).doesNotContain("lista negra", "blacklist", "no se presentó", "juan");
    }

    @Test
    void theAdminCanEditTheMessageAndItIsUsedAtOnce() {
        block("525512345678");
        shop.updateProfile(new UpdateShopProfileRequest(null, "Llámanos para aclararlo."));
        assertThat(blacklist.handleIncoming("525512345678", NOW)).isInstanceOfSatisfying(IncomingCheck.BlockedReply.class,
                r -> assertThat(r.message()).isEqualTo("Llámanos para aclararlo."));
    }

    @Test
    void tenSimultaneousMessagesFromABlockedNumberGetExactlyOneReply() throws Exception {
        block("525512345678");
        CountDownLatch start = new CountDownLatch(1);
        List<IncomingCheck> results = new CopyOnWriteArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    results.add(blacklist.handleIncoming("525512345678", NOW));
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertThat(results.stream().filter(r -> r instanceof IncomingCheck.BlockedReply)).hasSize(1);
        assertThat(results.stream().filter(r -> r instanceof IncomingCheck.BlockedSilent)).hasSize(9);
    }

    @Test
    void removalTakesEffectImmediately() {
        BlockedEntryResponse entry = block("525512345678");
        assertThat(blacklist.isBlocked("525512345678")).isTrue();
        blacklist.unblock(admin.getId(), entry.id(), NOW);
        assertThat(blacklist.isBlocked("525512345678")).isFalse();
        assertThat(blacklist.handleIncoming("525512345678", NOW)).isInstanceOf(IncomingCheck.NotBlocked.class);
    }

    // ------------------------------------------------------------------ defence in depth (RN-43)

    @Test
    void aBlockedCustomerCannotHoldASlot() {
        block("525512345678"); // Ana's number, in another form than the one stored
        assertThatThrownBy(() -> booking.createHold(ana.getId(), "HAIRCUT", mx("10:00"), null, NOW)).isInstanceOf(CustomerBlockedException.class)
                .hasMessageNotContaining("blacklist").hasMessageNotContaining("No se presentó");
        assertThat(appointments.count()).isZero();
    }

    @Test
    void someoneBlockedInTheMiddleOfAConversationCannotConfirmAndTheHoldIsLeftToExpire() {
        AppointmentEntity held = booking.createHold(ana.getId(), "HAIRCUT", mx("10:00"), null, NOW);
        BlockedEntryResponse entry = block("5215512345678");
        assertThatThrownBy(() -> booking.confirm(held.getId(), ana.getId(), NOW.plus(1, ChronoUnit.MINUTES))).isInstanceOf(CustomerBlockedException.class);
        assertThat(appointments.findById(held.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.HELD);
        assertThat(booking.expireStaleHolds(NOW.plus(6, ChronoUnit.MINUTES))).isEqualTo(1);

        // unblocked, a new hold works again
        blacklist.unblock(admin.getId(), entry.id(), NOW);
        assertThat(booking.createHold(ana.getId(), "HAIRCUT", mx("10:00"), null, NOW.plus(7, ChronoUnit.MINUTES)).getStatus()).isEqualTo(AppointmentStatus.HELD);
    }

    @Test
    void blockingNeverCancelsAnAppointmentTheCustomerAlreadyHas() {
        AppointmentEntity confirmed = booking.confirm(booking.createHold(ana.getId(), "HAIRCUT", mx("10:00"), null, NOW).getId(), ana.getId(), NOW.plus(1, ChronoUnit.MINUTES));
        block("5215512345678");
        // the admin decides what to do with it: nothing happens automatically
        assertThat(appointments.findById(confirmed.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        // and confirming it again stays a harmless no-op
        assertThat(booking.confirm(confirmed.getId(), ana.getId(), NOW.plus(2, ChronoUnit.MINUTES)).getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
    }

    @Test
    void anotherCustomerIsNotAffected() {
        block("5215512345678");
        CustomerEntity luis = new CustomerEntity();
        luis.setWaNumber("5215598765432");
        luis.setName("Luis");
        luis = customers.saveAndFlush(luis);
        assertThat(booking.createHold(luis.getId(), "HAIRCUT", mx("10:00"), null, NOW).getStatus()).isEqualTo(AppointmentStatus.HELD);
    }
}
