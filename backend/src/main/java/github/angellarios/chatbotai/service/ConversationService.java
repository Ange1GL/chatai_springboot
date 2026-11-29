package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import github.angellarios.chatbotai.dto.response.ShopSettingsResponse;
import github.angellarios.chatbotai.exception.ActiveLimitReachedException;
import github.angellarios.chatbotai.exception.ChangeTooLateException;
import github.angellarios.chatbotai.exception.CustomerBlockedException;
import github.angellarios.chatbotai.exception.CustomerNameRequiredException;
import github.angellarios.chatbotai.exception.HoldExpiredException;
import github.angellarios.chatbotai.exception.InvalidStatusTransitionException;
import github.angellarios.chatbotai.exception.SlotNotAvailableException;
import github.angellarios.chatbotai.exception.SlotTakenException;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import github.angellarios.chatbotai.model.ConversationEntity;
import github.angellarios.chatbotai.model.ConversationStep;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.MessageDirection;
import github.angellarios.chatbotai.model.ServiceEntity;
import github.angellarios.chatbotai.service.availability.Slot;
import github.angellarios.chatbotai.service.assistant.AssistantService;
import github.angellarios.chatbotai.service.availability.SlotCalculator;
import github.angellarios.chatbotai.service.conversation.BotReply;
import github.angellarios.chatbotai.service.conversation.ConversationState;
import github.angellarios.chatbotai.service.conversation.ConversationStore;
import github.angellarios.chatbotai.service.conversation.DayPart;
import github.angellarios.chatbotai.service.conversation.Formats;
import github.angellarios.chatbotai.service.conversation.Interpreter;
import github.angellarios.chatbotai.service.conversation.Messages;
import github.angellarios.chatbotai.service.queue.JobQueueService;
import github.angellarios.chatbotai.service.queue.Queues;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessage;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessageHandler;
import github.angellarios.chatbotai.util.KeyedLock;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The booking conversation (RN-06..RN-13, RN-32). It is a state machine kept in the database:
 *
 * <pre>IDLE -> [AWAITING_NAME] -> SELECTING_SERVICE -> SELECTING_DAY -> SELECTING_SLOT -> CONFIRMING -> IDLE</pre>
 *
 * <p>Every known step uses WhatsApp lists and buttons (RN-13), so the normal path needs no AI. Free text is read by simple
 * rules ({@link Interpreter}). What they cannot read is answered with a one-line reminder and the same question (RN-11);
 * after two misses in a row a fixed menu appears (RN-12).
 *
 * <p>The backend decides everything (RN-27): prices, times and booking status come from the database through the
 * services; the customer's number comes from the webhook (RN-07). Each turn sends exactly one message, through the
 * queue, so a flaky network can retry the send without re-running the step. Messages from one customer are handled one at
 * a time. This class is deliberately not transactional: every step is its own short transaction, and nothing slow runs
 * inside one.
 */
@Service
public class ConversationService implements IncomingMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(ConversationService.class);

    /** A conversation left in the middle of a booking for this long starts over. */
    private static final Duration STALE_AFTER = Duration.ofMinutes(30);
    /** RN-12: after this many messages we could not read, show the fixed menu. */
    private static final int MAX_MISSES = 2;
    /** How many days ahead the day menu looks. */
    private static final int DAYS_AHEAD = 14;

    /** The customer as this turn knows them: the name may change during the turn (RN-08). */
    private record Who(Long id, String name) {
    }

    /** Everything a turn needs besides the stored state. */
    private record Ctx(Long conversationId, IncomingMessage message, Who customer, ShopSettingsResponse settings, ZoneId zone, LocalDate today, Instant now,
                       Long rescheduleId) {
        Ctx withName(String name) {
            return new Ctx(conversationId, message, new Who(customer.id(), name), settings, zone, today, now, rescheduleId);
        }

        /** RN-36: the confirmed appointment this turn is moving, or null. Every state the turn builds carries it on. */
        Ctx withReschedule(Long appointmentId) {
            return new Ctx(conversationId, message, customer, settings, zone, today, now, appointmentId);
        }
    }

    /** The answer of one turn and the state that goes with it. */
    private record Turn(BotReply reply, ConversationState state) {
    }

    private record SlotOptions(String prefix, Instant nearTo, Integer wantedMinutes, DayPart dayPart) {
        static final SlotOptions NONE = new SlotOptions(null, null, null, null);

        /** What the text asks for: a clock time ("a las 4") or, failing that, a part of the day ("en la tarde"). */
        static SlotOptions wanting(String text) {
            Integer minutes = Interpreter.parseTime(text).orElse(null);
            return new SlotOptions(null, null, minutes, minutes == null ? Interpreter.parseDayPart(text).orElse(null) : null);
        }

        static SlotOptions withPrefix(String prefix, Instant nearTo) {
            return new SlotOptions(prefix, nearTo, null, null);
        }
    }

    private final ConversationStore store;
    private final CatalogService catalog;
    private final AvailabilityService availability;
    private final BookingService booking;
    private final ShopService shop;
    private final CustomerService customers;
    private final JobQueueService queue;
    private final AssistantService assistant;
    private final Clock clock;
    private final KeyedLock<Long> locks = new KeyedLock<>();

    public ConversationService(ConversationStore store, CatalogService catalog, AvailabilityService availability, BookingService booking,
                               ShopService shop, CustomerService customers, JobQueueService queue, AssistantService assistant, Clock clock) {
        this.assistant = assistant;
        this.store = store;
        this.catalog = catalog;
        this.availability = availability;
        this.booking = booking;
        this.shop = shop;
        this.customers = customers;
        this.queue = queue;
        this.clock = clock;
    }

    @Override
    public void handle(IncomingMessage message, CustomerEntity customer) {
        locks.run(customer.getId(), () -> process(message, customer));
    }

    private void process(IncomingMessage message, CustomerEntity customer) {
        Instant now = clock.instant();
        ShopSettingsResponse settings = shop.get();
        ZoneId zone = ZoneId.of(settings.timeZone());
        ConversationEntity stored = store.getOrCreate(customer.getId());
        Ctx ctx = new Ctx(stored.getId(), message, new Who(customer.getId(), customer.getName()), settings, zone, Formats.todayIn(zone, now), now, null);
        store.appendMessage(stored.getId(), MessageDirection.IN, describeIncoming(message));

        ConversationState state = ConversationState.of(stored);
        log.info("Conversation turn started: step={} input={} id={}", state.step(), message.kind(), message.waMessageId());
        Turn turn;
        try {
            state = startOverIfStale(state, stored.getLastMessageAt(), ctx);
            // RN-36: while a booking is being chosen, the appointment being moved rides along in every state
            ctx = ctx.withReschedule(isBookingStep(state.step()) ? state.rescheduleAppointmentId() : null);
            turn = decide(state, ctx);
        } catch (RuntimeException e) {
            // Re-running a step could book twice, so the failure is logged and the customer is told to retry.
            log.error("Conversation step failed", e);
            turn = new Turn(BotReply.text(Messages.Texts.TECHNICAL_PROBLEM), state);
        }

        store.save(stored.getId(), turn.state(), now);
        store.appendMessage(stored.getId(), MessageDirection.OUT, turn.reply().body());
        log.info("Conversation turn done: step {} -> {}, reply={} (queued to send) id={}", state.step(), turn.state().step(), turn.reply().kind(), message.waMessageId());
        queue.enqueue(Queues.WHATSAPP_SEND, turn.reply().toOutbound(message.from()));
    }

    // ---------------------------------------------------------------- routing

    private Turn decide(ConversationState state, Ctx ctx) {
        IncomingMessage message = ctx.message();
        String text = message.kind() == IncomingMessage.Kind.TEXT && message.text() != null ? message.text() : "";

        // "menu", "inicio", or the "change service" row: start over from anywhere
        if (Messages.Ids.RESTART.equals(message.replyId()) || (!text.isEmpty() && Interpreter.wantsRestart(text))) {
            releaseActiveHold(state, ctx);
            return catalogTurn(ctx, Messages.Texts.RESTART);
        }

        // "mis citas", "reprogramar", "cancelar mi cita" (RN-35). Not while a new booking waits for its confirmation or a
        // cancellation waits for its yes/no: there the buttons and the yes/no words decide.
        boolean asksForAppointments = Messages.Ids.MY_APPOINTMENTS.equals(message.replyId())
                || (!text.isEmpty() && Interpreter.wantsMyAppointments(text) && state.step() != ConversationStep.CONFIRMING
                && state.step() != ConversationStep.CANCEL_CONFIRMING && state.step() != ConversationStep.AWAITING_NAME);
        if (asksForAppointments) {
            releaseActiveHold(state, ctx);
            return myAppointmentsTurn(ctx, null);
        }

        return switch (state.step()) {
            case MY_APPOINTMENTS -> onMyAppointments(state, ctx);
            case APPOINTMENT_ACTION -> onAppointmentAction(state, ctx, text);
            case CANCEL_CONFIRMING -> onCancelConfirming(state, ctx, text);
            case IDLE -> onIdle(state, ctx, text);
            case AWAITING_NAME -> onName(state, ctx, text);
            case SELECTING_SERVICE -> onService(state, ctx, text);
            case SELECTING_DAY -> onDay(state, ctx, text);
            case SELECTING_SLOT -> onSlot(state, ctx, text);
            case CONFIRMING -> onConfirming(state, ctx, text);
        };
    }

    // ---------------------------------------------------------------- steps

    /** RN-06: any first message starts the conversation (the blacklist already ran, RN-41). */
    private Turn onIdle(ConversationState state, Ctx ctx, String text) {
        if (ctx.customer().name() == null || ctx.customer().name().isBlank()) {
            // RN-08: the profile had no name: ask once
            return new Turn(Messages.namePrompt(ctx.settings().name()), ConversationState.at(ConversationStep.AWAITING_NAME));
        }
        String intro = Messages.greeting(ctx.settings().name(), ctx.customer().name());
        List<CatalogItemResponse> items = catalog.listForCustomers();
        // "Quiero un corte" in the very first message skips the menu, and "...el martes a las 4" skips the days too
        Optional<ServiceEntity> service = text.isEmpty() ? Optional.empty()
                : Interpreter.matchService(text, items).flatMap(catalog::findActiveByCode);
        if (service.isPresent()) {
            Optional<LocalDate> date = Interpreter.parseDay(text, ctx.today());
            if (date.isPresent()) {
                return slotsTurn(ctx, service.get(), date.get(), SlotOptions.wanting(text));
            }
            return daysTurn(ctx, service.get(), intro);
        }
        return catalogTurn(ctx, intro);
    }

    private Turn onName(ConversationState state, Ctx ctx, String text) {
        Optional<String> typed = ctx.message().kind() == IncomingMessage.Kind.TEXT ? Interpreter.cleanName(text) : Optional.empty();
        String name;
        if (typed.isPresent()) {
            name = typed.get();
        } else if (state.failedAttempts() + 1 < MAX_MISSES) {
            return new Turn(Messages.nameRetry(), state.withFailedAttempts(state.failedAttempts() + 1));
        } else {
            name = Messages.Texts.NAME_FALLBACK; // asked enough: do not block the booking
        }
        customers.setName(ctx.customer().id(), name);
        return catalogTurn(ctx.withName(name), Messages.Texts.nameSaved(name));
    }

    private Turn onService(ConversationState state, Ctx ctx, String text) {
        String replyId = ctx.message().replyId();
        Optional<String> code = replyId != null && replyId.startsWith(Messages.Ids.SERVICE_PREFIX)
                ? Optional.of(replyId.substring(Messages.Ids.SERVICE_PREFIX.length()))
                : text.isEmpty() ? Optional.empty() : Interpreter.matchService(text, catalog.listForCustomers());
        Optional<ServiceEntity> service = code.flatMap(catalog::findActiveByCode);
        if (service.isPresent()) {
            return daysTurn(ctx, service.get(), null);
        }
        if (!text.isEmpty() && Interpreter.isNo(text)) {
            return goodbye(ctx);
        }
        return misunderstood(state, ctx);
    }

    private Turn onDay(ConversationState state, Ctx ctx, String text) {
        Optional<ServiceEntity> service = selectedService(state);
        if (service.isEmpty()) {
            return catalogTurn(ctx, Messages.Texts.RESTART);
        }
        String replyId = ctx.message().replyId();
        Optional<LocalDate> date = replyId != null && replyId.startsWith(Messages.Ids.DAY_PREFIX)
                ? parseDate(replyId.substring(Messages.Ids.DAY_PREFIX.length()))
                : text.isEmpty() ? Optional.empty() : Interpreter.parseDay(text, ctx.today());
        if (date.isPresent()) {
            // "el martes a las 4" names the time too
            return slotsTurn(ctx, service.get(), date.get(), text.isEmpty() ? SlotOptions.NONE : SlotOptions.wanting(text));
        }
        if (!text.isEmpty() && Interpreter.isNo(text)) {
            return goodbye(ctx);
        }
        return misunderstood(state, ctx);
    }

    private Turn onSlot(ConversationState state, Ctx ctx, String text) {
        Optional<ServiceEntity> service = selectedService(state);
        Optional<LocalDate> selectedDate = state.selectedDate() == null ? Optional.empty() : parseDate(state.selectedDate());
        if (service.isEmpty() || selectedDate.isEmpty()) {
            return service.isPresent() ? daysTurn(ctx, service.get(), null) : catalogTurn(ctx, Messages.Texts.RESTART);
        }
        String replyId = ctx.message().replyId();

        if (Messages.Ids.OTHER_DAY.equals(replyId)) {
            return daysTurn(ctx, service.get(), null);
        }
        if (replyId != null && replyId.startsWith(Messages.Ids.SLOT_PREFIX)) {
            try {
                return bookTurn(ctx, service.get(), Instant.parse(replyId.substring(Messages.Ids.SLOT_PREFIX.length())));
            } catch (DateTimeParseException e) {
                return misunderstood(state, ctx);
            }
        }
        if (!text.isEmpty()) {
            Optional<LocalDate> otherDay = Interpreter.parseDay(text, ctx.today());
            Optional<Integer> minutes = Interpreter.parseTime(text, otherDay.isEmpty());
            Optional<DayPart> part = minutes.isEmpty() ? Interpreter.parseDayPart(text) : Optional.empty();
            if (otherDay.isPresent() || minutes.isPresent() || part.isPresent()) {
                return slotsTurn(ctx, service.get(), otherDay.orElse(selectedDate.get()),
                        new SlotOptions(null, null, minutes.orElse(null), part.orElse(null)));
            }
            if (Interpreter.isNo(text)) {
                return goodbye(ctx);
            }
        }
        return misunderstood(state, ctx);
    }

    /** RN-09: only an explicit confirmation moves the appointment to CONFIRMED. */
    private Turn onConfirming(ConversationState state, Ctx ctx, String text) {
        Optional<AppointmentEntity> appointment = state.activeAppointmentId() == null ? Optional.empty()
                : booking.findOwned(state.activeAppointmentId(), ctx.customer().id());
        if (appointment.isEmpty() || appointment.get().getStatus() != AppointmentStatus.HELD || appointment.get().getExpiresAt() == null
                || !appointment.get().getExpiresAt().isAfter(ctx.now())) {
            return expiredTurn(state, ctx, appointment.orElse(null));
        }

        String replyId = ctx.message().replyId();
        boolean confirms = Messages.Ids.CONFIRM_YES.equals(replyId) || (!text.isEmpty() && Interpreter.confirms(text));
        boolean changes = Messages.Ids.CONFIRM_CHANGE.equals(replyId) || (!text.isEmpty() && Interpreter.wantsChange(text));
        boolean cancels = Messages.Ids.CONFIRM_CANCEL.equals(replyId) || (!text.isEmpty() && Interpreter.isNo(text));

        if (confirms) {
            return confirmTurn(state, ctx, appointment.get());
        }
        if (changes) {
            releaseActiveHold(state, ctx);
            return catalogTurn(ctx, Messages.Texts.CHANGE_SERVICE);
        }
        if (cancels) {
            releaseActiveHold(state, ctx);
            return goodbye(ctx);
        }
        return misunderstood(state, ctx);
    }

    // ---------------------------------------------------------------- my appointments (RN-35, RN-36, RN-37)

    private Turn onMyAppointments(ConversationState state, Ctx ctx) {
        String replyId = ctx.message().replyId();
        if (replyId != null && replyId.startsWith(Messages.Ids.APPOINTMENT_PREFIX)) {
            Optional<AppointmentEntity> chosen = parseId(replyId.substring(Messages.Ids.APPOINTMENT_PREFIX.length())).flatMap(id -> upcomingOwned(id, ctx));
            if (chosen.isPresent()) {
                return actionsTurn(ctx, chosen.get());
            }
            return myAppointmentsTurn(ctx, Messages.Texts.APPOINTMENT_GONE);
        }
        return misunderstood(state, ctx);
    }

    /** The one appointment was chosen: move it, cancel it, or go back. */
    private Turn onAppointmentAction(ConversationState state, Ctx ctx, String text) {
        Optional<AppointmentEntity> target = state.rescheduleAppointmentId() == null ? Optional.empty() : upcomingOwned(state.rescheduleAppointmentId(), ctx);
        if (target.isEmpty()) {
            return myAppointmentsTurn(ctx, Messages.Texts.APPOINTMENT_GONE);
        }
        String replyId = ctx.message().replyId();
        if (Messages.Ids.MANAGE_BACK.equals(replyId)) {
            return myAppointmentsTurn(ctx, null);
        }
        boolean cancels = Messages.Ids.MANAGE_CANCEL.equals(replyId) || (!text.isEmpty() && Interpreter.wantsCancel(text));
        boolean moves = Messages.Ids.MANAGE_RESCHEDULE.equals(replyId) || (!text.isEmpty() && !cancels && Interpreter.wantsReschedule(text));
        if (!cancels && !moves) {
            return misunderstood(state, ctx);
        }
        AppointmentEntity appointment = target.get();
        if (!booking.customerMayChange(appointment, ctx.now())) {
            return new Turn(BotReply.text(Messages.Texts.tooLate(ctx.settings().cancellationMinHours())), state);
        }
        if (cancels) {
            return new Turn(Messages.cancelQuestion(summaryOf(appointment, appointment.getService(), ctx)),
                    new ConversationState(ConversationStep.CANCEL_CONFIRMING, null, null, null, appointment.getId(), 0));
        }
        // RN-36: the same service; the old appointment stays until the new time is confirmed
        Optional<ServiceEntity> service = catalog.findById(appointment.getServiceId()).filter(ServiceEntity::isActive);
        if (service.isEmpty()) {
            return new Turn(BotReply.text(Messages.Texts.SERVICE_NOT_AVAILABLE), state);
        }
        return daysTurn(ctx.withReschedule(appointment.getId()), service.get(), Messages.Texts.rescheduleIntro(summaryOf(appointment, service.get(), ctx)));
    }

    /** RN-35: cancelling asks for confirmation first; this is the answer. */
    private Turn onCancelConfirming(ConversationState state, Ctx ctx, String text) {
        Optional<AppointmentEntity> target = state.rescheduleAppointmentId() == null ? Optional.empty() : upcomingOwned(state.rescheduleAppointmentId(), ctx);
        if (target.isEmpty()) {
            return myAppointmentsTurn(ctx, Messages.Texts.APPOINTMENT_GONE);
        }
        String replyId = ctx.message().replyId();
        boolean yes = Messages.Ids.CANCEL_YES.equals(replyId) || (!text.isEmpty() && Interpreter.confirms(text));
        boolean no = Messages.Ids.CANCEL_NO.equals(replyId) || (!text.isEmpty() && Interpreter.isNo(text));
        if (yes) {
            AppointmentEntity appointment = target.get();
            Messages.AppointmentSummary summary = summaryOf(appointment, appointment.getService(), ctx);
            try {
                booking.cancelByCustomer(appointment.getId(), ctx.customer().id(), ctx.now());
                return new Turn(Messages.appointmentCancelled(summary), ConversationState.IDLE);
            } catch (ChangeTooLateException e) {
                return new Turn(BotReply.text(Messages.Texts.tooLate(e.getMinHours())), ConversationState.IDLE);
            } catch (InvalidStatusTransitionException e) {
                return myAppointmentsTurn(ctx, Messages.Texts.APPOINTMENT_GONE);
            }
        }
        if (no) {
            return new Turn(BotReply.text(Messages.Texts.KEPT), ConversationState.IDLE);
        }
        return misunderstood(state, ctx);
    }

    /** The list of upcoming appointments (RN-35), or the menu if there are none. */
    private Turn myAppointmentsTurn(Ctx ctx, String intro) {
        List<AppointmentEntity> upcoming = booking.upcoming(ctx.customer().id(), ctx.now());
        if (upcoming.isEmpty()) {
            return catalogTurn(ctx, intro == null ? Messages.Texts.NO_UPCOMING : intro + "\n" + Messages.Texts.NO_UPCOMING);
        }
        BotReply list = Messages.myAppointments(upcoming.stream().map(a -> {
            Formats.LocalParts when = Formats.localParts(a.getStartsAt(), ctx.zone());
            return new Messages.UpcomingAppointment(a.getId(), a.getService().getName(), when.date(), when.minutes());
        }).toList());
        return new Turn(intro == null ? list : list.withPrefix(intro), ConversationState.at(ConversationStep.MY_APPOINTMENTS));
    }

    private Turn actionsTurn(Ctx ctx, AppointmentEntity appointment) {
        boolean mayChange = booking.customerMayChange(appointment, ctx.now());
        BotReply reply = Messages.appointmentActions(summaryOf(appointment, appointment.getService(), ctx), mayChange, ctx.settings().cancellationMinHours());
        return new Turn(reply, new ConversationState(ConversationStep.APPOINTMENT_ACTION, null, null, null, appointment.getId(), 0));
    }

    /** An appointment of this customer that is still confirmed and upcoming (never someone else's, RN-28). */
    private Optional<AppointmentEntity> upcomingOwned(Long id, Ctx ctx) {
        return booking.upcoming(ctx.customer().id(), ctx.now()).stream().filter(a -> a.getId().equals(id)).findFirst();
    }

    private static Optional<Long> parseId(String raw) {
        try {
            return Optional.of(Long.parseLong(raw));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** The AI only helps with choosing a new booking, not with managing an existing appointment (a cancel is never the model's). */
    private static boolean isBookingStepOrMenu(ConversationStep step) {
        return step == ConversationStep.SELECTING_SERVICE || step == ConversationStep.SELECTING_DAY || step == ConversationStep.SELECTING_SLOT;
    }

    /** In these steps the appointment being moved rides along in the state. */
    private static boolean isBookingStep(ConversationStep step) {
        return step == ConversationStep.SELECTING_DAY || step == ConversationStep.SELECTING_SLOT || step == ConversationStep.CONFIRMING;
    }

    // ---------------------------------------------------------------- turns

    private Turn catalogTurn(Ctx ctx, String intro) {
        List<CatalogItemResponse> items = catalog.listForCustomers();
        if (items.isEmpty()) {
            return new Turn(BotReply.text(Messages.Texts.CATALOG_EMPTY), ConversationState.IDLE);
        }
        // RN-35: "Mis citas" is on the menu only for a customer who has an upcoming confirmed appointment
        boolean hasAppointments = booking.hasUpcoming(ctx.customer().id(), ctx.now());
        return new Turn(Messages.catalogMenu(intro, items, hasAppointments), ConversationState.at(ConversationStep.SELECTING_SERVICE));
    }

    /** The next few days that still have room for this service. */
    private Turn daysTurn(Ctx ctx, ServiceEntity service, String intro) {
        List<LocalDate> days = availability.daysWithSlots(service.getCode(), ctx.today(), DAYS_AHEAD, ctx.now()).stream().limit(Messages.MAX_OFFERED_DAYS).toList();
        if (days.isEmpty()) {
            return new Turn(BotReply.text(Messages.Texts.NO_DAYS), ConversationState.IDLE);
        }
        BotReply reply = Messages.dayMenu(asCatalogItem(service), days, ctx.today());
        return new Turn(intro == null ? reply : reply.withPrefix(intro),
                new ConversationState(ConversationStep.SELECTING_DAY, service.getId(), null, null, ctx.rescheduleId(), 0));
    }

    /** Up to 9 free times of a day (a list holds 10 rows: the last is "Otro día"). With a wanted time: that exact slot books, else the nearest ones show, plus others spread over the day. */
    private Turn slotsTurn(Ctx ctx, ServiceEntity service, LocalDate date, SlotOptions options) {
        List<Slot> daySlots = availability.getSlots(service.getCode(), date, ctx.now());
        if (daySlots.isEmpty()) {
            Turn days = daysTurn(ctx, service, null);
            return days.reply().kind() == BotReply.Kind.LIST ? new Turn(days.reply().withPrefix(Messages.Texts.NO_SLOTS), days.state()) : days;
        }

        String prefix = options.prefix();
        List<Slot> slots = daySlots;
        DayPart part = options.dayPart();
        if (part != null) {
            List<Slot> inPart = daySlots.stream().filter(s -> part.includes(minutesOf(s))).toList();
            if (inPart.isEmpty()) {
                prefix = prefix == null ? Messages.Texts.noSlotsIn(part) : prefix;
            } else {
                slots = inPart;
            }
        }
        Instant nearTo = options.nearTo();
        if (options.wantedMinutes() != null) {
            int wanted = options.wantedMinutes();
            Optional<Slot> exact = slots.stream().filter(s -> minutesOf(s) == wanted).findFirst();
            if (exact.isPresent()) {
                return bookTurn(ctx, service, exact.get().startsAt());
            }
            nearTo = Formats.instantAt(date, wanted, ctx.zone());
            if (prefix == null) {
                prefix = Messages.Texts.NO_EXACT_TIME;
            }
        }

        List<Slot> offered = nearTo != null ? SlotCalculator.pickNearestAndSpread(slots, nearTo, Messages.MAX_OFFERED_SLOTS, Messages.NEAREST_OFFERED_SLOTS)
                : SlotCalculator.pickEvenly(slots, Messages.MAX_OFFERED_SLOTS);
        BotReply reply = Messages.slotMenu(date, offered.stream().map(s -> new Messages.OfferedSlot(s.startsAt(), minutesOf(s))).toList());
        return new Turn(prefix == null ? reply : reply.withPrefix(prefix),
                new ConversationState(ConversationStep.SELECTING_SLOT, service.getId(), date.toString(), null, ctx.rescheduleId(), 0));
    }

    /** The customer picked a time: hold it, and show the summary to confirm (RN-09, RN-22). */
    private Turn bookTurn(Ctx ctx, ServiceEntity service, Instant startsAt) {
        LocalDate date = Formats.localParts(startsAt, ctx.zone()).date();
        try {
            AppointmentEntity held = ctx.rescheduleId() == null
                    ? booking.createHold(ctx.customer().id(), service.getCode(), startsAt, ctx.customer().name(), ctx.now())
                    : booking.createHold(ctx.customer().id(), service.getCode(), startsAt, ctx.customer().name(), ctx.now(), ctx.rescheduleId());
            return holdSummaryTurn(ctx, service, held);
        } catch (SlotTakenException e) {
            // RN-24: the slot went to someone else; offer the nearest ones
            return slotsTurn(ctx, service, date, SlotOptions.withPrefix(Messages.Texts.SLOT_TAKEN, startsAt));
        } catch (SlotNotAvailableException e) {
            return slotsTurn(ctx, service, date, SlotOptions.withPrefix(Messages.Texts.SLOT_NOT_AVAILABLE, startsAt));
        } catch (ActiveLimitReachedException e) {
            return new Turn(BotReply.text(Messages.Texts.activeLimit(e.getLimit())), ConversationState.IDLE);
        } catch (CustomerBlockedException e) {
            // RN-43: blocked in the middle of the conversation. The fixed message, never the reason.
            return new Turn(BotReply.text(ctx.settings().blockedMessage()), ConversationState.IDLE);
        } catch (CustomerNameRequiredException e) {
            return new Turn(Messages.namePrompt(ctx.settings().name()), ConversationState.at(ConversationStep.AWAITING_NAME));
        }
    }

    /** A hold exists: the backend writes the summary to confirm (RN-09). */
    private Turn holdSummaryTurn(Ctx ctx, ServiceEntity service, AppointmentEntity held) {
        BotReply summary = Messages.confirmationSummary(summaryOf(held, service, ctx), ctx.settings().holdMinutes());
        return new Turn(
                ctx.rescheduleId() == null ? summary : summary.withPrefix(Messages.Texts.RESCHEDULE_REVIEW),
                new ConversationState(ConversationStep.CONFIRMING, service.getId(), Formats.localParts(held.getStartsAt(), ctx.zone()).date().toString(),
                        held.getId(), ctx.rescheduleId(), 0));
    }

    private Turn confirmTurn(ConversationState state, Ctx ctx, AppointmentEntity appointment) {
        boolean moving = ctx.rescheduleId() != null;
        try {
            // RN-36: moving = confirm the new time and cancel the old one in one transaction
            AppointmentEntity confirmed = moving
                    ? booking.reschedule(ctx.rescheduleId(), appointment.getId(), ctx.customer().id(), ctx.now())
                    : booking.confirm(appointment.getId(), ctx.customer().id(), ctx.now());
            ServiceEntity service = catalog.findById(confirmed.getServiceId()).orElseThrow(() -> new IllegalStateException("service of an appointment is missing")); // never deleted (RN-05)
            BotReply done = Messages.bookingConfirmed(summaryOf(confirmed, service, ctx));
            return new Turn(moving ? done.withPrefix(Messages.Texts.RESCHEDULED) : done, ConversationState.IDLE);
        } catch (HoldExpiredException e) {
            return expiredTurn(state, ctx, appointment);
        } catch (CustomerBlockedException e) {
            return new Turn(BotReply.text(ctx.settings().blockedMessage()), ConversationState.IDLE);
        } catch (ChangeTooLateException e) {
            releaseActiveHold(state, ctx);
            return new Turn(BotReply.text(Messages.Texts.tooLate(e.getMinHours())), ConversationState.IDLE);
        } catch (InvalidStatusTransitionException e) {
            releaseActiveHold(state, ctx);
            return catalogTurn(ctx.withReschedule(null), moving ? Messages.Texts.APPOINTMENT_GONE : Messages.Texts.RESTART);
        }
    }

    /** The hold ran out (RN-22): say so and show the free times again. */
    private Turn expiredTurn(ConversationState state, Ctx ctx, AppointmentEntity appointment) {
        if (appointment != null && appointment.getStatus() == AppointmentStatus.HELD) {
            try {
                booking.releaseHold(appointment.getId(), ctx.customer().id());
            } catch (RuntimeException ignored) {
                // best effort: it would expire by itself anyway
            }
        }
        Optional<ServiceEntity> service = selectedService(state);
        Optional<LocalDate> date = state.selectedDate() == null ? Optional.empty() : parseDate(state.selectedDate());
        if (service.isPresent() && date.isPresent() && !date.get().isBefore(ctx.today())) {
            return slotsTurn(ctx, service.get(), date.get(), SlotOptions.withPrefix(Messages.Texts.HOLD_EXPIRED, null));
        }
        return catalogTurn(ctx, Messages.Texts.HOLD_EXPIRED);
    }

    private Turn goodbye(Ctx ctx) {
        // RN-36: abandoning a move leaves the original appointment untouched
        return new Turn(BotReply.text(ctx.rescheduleId() == null ? Messages.Texts.NOTHING_BOOKED : Messages.Texts.RESCHEDULE_ABORTED), ConversationState.IDLE);
    }

    /**
     * RN-11, RN-12: not understood. The AI gets the first try (when it is on): it may hold a slot or answer a question, but
     * never confirms. If it cannot help: first time, one line and the same question again; second time in a row, the fixed
     * menu of services.
     */
    private Turn misunderstood(ConversationState state, Ctx ctx) {
        Optional<Turn> byAssistant = askAssistant(state, ctx);
        if (byAssistant.isPresent()) {
            return byAssistant.get();
        }
        int misses = state.failedAttempts() + 1;
        if (misses >= MAX_MISSES) {
            releaseActiveHold(state, ctx);
            return catalogTurn(ctx, Messages.Texts.NOT_UNDERSTOOD);
        }
        Turn again = repeatQuestion(state, ctx);
        return new Turn(again.reply().withPrefix(Messages.Texts.OFF_TOPIC), again.state().withFailedAttempts(misses));
    }

    /**
     * The AI's turn at a message the rules could not read. It never runs at the confirmation step (that step is buttons: a
     * second hold there could clash with the first). A held slot goes to the backend's own summary; a spoken answer is
     * put in front of the current question, so the flow continues; anything else falls back to the rules.
     */
    private Optional<Turn> askAssistant(ConversationState state, Ctx ctx) {
        IncomingMessage message = ctx.message();
        if (!assistant.enabled() || state.step() == ConversationStep.CONFIRMING || !isBookingStepOrMenu(state.step()) || ctx.rescheduleId() != null
                || message.kind() != IncomingMessage.Kind.TEXT || message.text() == null || message.text().isBlank()) {
            return Optional.empty();
        }
        AssistantService.Outcome outcome = assistant.interpret(new AssistantService.Turn(ctx.conversationId(), ctx.customer().id(), ctx.customer().name(),
                ctx.settings().name(), message.text(), describeState(state), ctx.today(), ctx.zone(), ctx.now()));
        return switch (outcome) {
            case AssistantService.Outcome.Held held -> catalog.findById(held.appointment().getServiceId()).map(service -> holdSummaryTurn(ctx, service, held.appointment()));
            case AssistantService.Outcome.Say say -> {
                if (state.step() == ConversationStep.SELECTING_SERVICE) {
                    yield Optional.of(catalogTurn(ctx, say.text()));
                }
                Turn again = repeatQuestion(state, ctx);
                yield Optional.of(new Turn(again.reply().withPrefix(say.text()), again.state()));
            }
            case AssistantService.Outcome.None none -> Optional.empty();
        };
    }

    /** The state as the model is told it (RN-32): the step, and the service and day chosen so far. */
    private String describeState(ConversationState state) {
        Optional<ServiceEntity> service = selectedService(state);
        String chosen = service.map(s -> "Servicio elegido: %s (código %s).".formatted(s.getName(), s.getCode())).orElse("Todavía no hay servicio elegido.");
        return switch (state.step()) {
            case SELECTING_DAY -> chosen + " El cliente debe elegir el día.";
            case SELECTING_SLOT -> chosen + " Día elegido: " + state.selectedDate() + ". El cliente debe elegir la hora.";
            default -> "El cliente está viendo el menú de servicios. " + chosen;
        };
    }

    /** The question of the current step, asked again. */
    private Turn repeatQuestion(ConversationState state, Ctx ctx) {
        Optional<ServiceEntity> service = selectedService(state);
        Optional<LocalDate> date = state.selectedDate() == null ? Optional.empty() : parseDate(state.selectedDate());
        switch (state.step()) {
            case MY_APPOINTMENTS:
                return myAppointmentsTurn(ctx, null);
            case APPOINTMENT_ACTION:
            case CANCEL_CONFIRMING: {
                Optional<AppointmentEntity> target = state.rescheduleAppointmentId() == null ? Optional.empty() : upcomingOwned(state.rescheduleAppointmentId(), ctx);
                if (target.isEmpty()) {
                    return myAppointmentsTurn(ctx, Messages.Texts.APPOINTMENT_GONE);
                }
                if (state.step() == ConversationStep.APPOINTMENT_ACTION) {
                    return new Turn(actionsTurn(ctx, target.get()).reply(), state);
                }
                return new Turn(Messages.cancelQuestion(summaryOf(target.get(), target.get().getService(), ctx)), state);
            }
            case SELECTING_DAY:
                return service.isPresent() ? daysTurn(ctx, service.get(), null) : catalogTurn(ctx, Messages.Texts.RESTART);
            case SELECTING_SLOT:
                return service.isPresent() && date.isPresent() ? slotsTurn(ctx, service.get(), date.get(), SlotOptions.NONE) : catalogTurn(ctx, Messages.Texts.RESTART);
            case CONFIRMING: {
                Optional<AppointmentEntity> held = state.activeAppointmentId() == null ? Optional.empty()
                        : booking.findOwned(state.activeAppointmentId(), ctx.customer().id());
                if (held.isPresent() && service.isPresent()) {
                    return new Turn(Messages.confirmationSummary(summaryOf(held.get(), service.get(), ctx), ctx.settings().holdMinutes()), state);
                }
                return catalogTurn(ctx, Messages.Texts.RESTART);
            }
            default:
                return catalogTurn(ctx, Messages.Texts.RESTART);
        }
    }

    // ---------------------------------------------------------------- helpers

    private Optional<ServiceEntity> selectedService(ConversationState state) {
        return state.selectedServiceId() == null ? Optional.empty() : catalog.findById(state.selectedServiceId()).filter(ServiceEntity::isActive);
    }

    private Messages.AppointmentSummary summaryOf(AppointmentEntity appointment, ServiceEntity service, Ctx ctx) {
        Formats.LocalParts when = Formats.localParts(appointment.getStartsAt(), ctx.zone());
        // the snapshot taken when the slot was held (RN-04), not today's catalog price
        return new Messages.AppointmentSummary(service.getName(), appointment.getPriceSnapshot(), appointment.getCurrencySnapshot(),
                when.date(), when.minutes(), appointment.getCustomerNameSnapshot());
    }

    private static CatalogItemResponse asCatalogItem(ServiceEntity service) {
        return new CatalogItemResponse(service.getCode(), service.getName(), service.getPrice(), service.getCurrency());
    }

    private static int minutesOf(Slot slot) {
        return slot.time().getHour() * 60 + slot.time().getMinute();
    }

    private static Optional<LocalDate> parseDate(String iso) {
        try {
            return Optional.of(LocalDate.parse(iso));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /** Frees the slot the customer was holding (best effort: it would expire by itself anyway). */
    private void releaseActiveHold(ConversationState state, Ctx ctx) {
        if (state.activeAppointmentId() != null) {
            try {
                booking.releaseHold(state.activeAppointmentId(), ctx.customer().id());
            } catch (RuntimeException ignored) {
                // see above
            }
        }
    }

    private ConversationState startOverIfStale(ConversationState state, Instant lastMessageAt, Ctx ctx) {
        if (state.step() == ConversationStep.IDLE || lastMessageAt == null || Duration.between(lastMessageAt, ctx.now()).compareTo(STALE_AFTER) <= 0) {
            return state;
        }
        releaseActiveHold(state, ctx);
        return ConversationState.IDLE;
    }

    /** What goes in the history for an incoming message. */
    private static String describeIncoming(IncomingMessage message) {
        return switch (message.kind()) {
            case TEXT -> message.text() == null ? "" : message.text();
            case BUTTON -> "[botón] " + firstNonNull(message.text(), message.replyId());
            case LIST -> "[lista] " + firstNonNull(message.text(), message.replyId());
            case OTHER -> "[mensaje no compatible]";
        };
    }

    private static String firstNonNull(String first, String second) {
        return first != null ? first : second != null ? second : "";
    }
}
