package github.angellarios.chatbotai.service.assistant;

import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import github.angellarios.chatbotai.exception.ActiveLimitReachedException;
import github.angellarios.chatbotai.exception.CustomerBlockedException;
import github.angellarios.chatbotai.exception.CustomerNameRequiredException;
import github.angellarios.chatbotai.exception.SlotNotAvailableException;
import github.angellarios.chatbotai.exception.SlotTakenException;
import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.service.AvailabilityService;
import github.angellarios.chatbotai.service.BookingService;
import github.angellarios.chatbotai.service.CatalogService;
import github.angellarios.chatbotai.service.availability.Slot;
import github.angellarios.chatbotai.service.availability.SlotCalculator;
import github.angellarios.chatbotai.service.conversation.Formats;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * What the model may do in one turn. An instance is made for one customer and one message and thrown away: it already
 * holds the customer, so no tool takes a phone number or a customer id (RN-28), and prompt injection cannot reach
 * another person's data. Every input is checked again here; the results are minimal (no ids, no personal data, no
 * durations).
 *
 * <p>There is deliberately no tool to confirm an appointment (RN-09): {@link #holdSlot} only holds the time for a few
 * minutes, and the customer confirms with a button.
 */
public final class AssistantTools {

    private static final int MAX_CALLS = 8;
    private static final int MAX_SLOTS_SHOWN = 8;
    private static final int MAX_DAYS_AHEAD = 30;

    public record CatalogLine(String serviceCode, String name, String price) {
    }

    public record SlotLine(String slotId, String time) {
    }

    public record SlotsResult(String error, String date, List<SlotLine> slots) {
    }

    public record HoldResult(String status, String note) {
    }

    private final CatalogService catalog;
    private final AvailabilityService availability;
    private final BookingService booking;
    private final Long customerId;
    private final String customerName;
    private final LocalDate today;
    private final ZoneId zone;
    private final Instant now;

    private final AtomicInteger calls = new AtomicInteger();
    /** Everything returned to the model: the guard allows it to repeat these prices and times, and nothing else. */
    private final List<String> outputs = new CopyOnWriteArrayList<>();
    private AppointmentEntity held;
    private boolean notUnderstood;
    private boolean sealed;

    public AssistantTools(CatalogService catalog, AvailabilityService availability, BookingService booking,
                          Long customerId, String customerName, LocalDate today, ZoneId zone, Instant now) {
        this.catalog = catalog;
        this.availability = availability;
        this.booking = booking;
        this.customerId = customerId;
        this.customerName = customerName;
        this.today = today;
        this.zone = zone;
        this.now = now;
    }

    @Tool(name = "get_catalog", description = "Lista los servicios que ofrece la barbería con su código y su precio. Es la única fuente de nombres y precios.")
    public List<CatalogLine> getCatalog() {
        if (calls.incrementAndGet() > MAX_CALLS) {
            return List.of();
        }
        List<CatalogLine> lines = new ArrayList<>();
        for (CatalogItemResponse item : catalog.listForCustomers()) {
            String price = Formats.formatPrice(item.priceCents(), item.currency());
            lines.add(new CatalogLine(item.code(), item.name(), price));
            outputs.add(price);
        }
        return lines;
    }

    @Tool(name = "get_available_slots", description = "Horarios libres de un servicio en un día. Devuelve hasta 8 horarios con su slotId; usa ese slotId en hold_slot. "
            + "Si el día no tiene horarios, la lista viene vacía.")
    public SlotsResult getAvailableSlots(
            @ToolParam(description = "Código del servicio, tal como lo devolvió get_catalog") String serviceCode,
            @ToolParam(description = "Día en formato yyyy-MM-dd") String date) {
        if (calls.incrementAndGet() > MAX_CALLS) {
            return new SlotsResult("DEMASIADAS_CONSULTAS", date, List.of());
        }
        if (catalog.findActiveByCode(String.valueOf(serviceCode)).isEmpty()) {
            return new SlotsResult("SERVICIO_DESCONOCIDO", date, List.of());
        }
        LocalDate day;
        try {
            day = LocalDate.parse(String.valueOf(date));
        } catch (DateTimeParseException e) {
            return new SlotsResult("FECHA_INVALIDA", date, List.of());
        }
        if (day.isBefore(today) || day.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {
            return new SlotsResult("FECHA_FUERA_DE_RANGO", date, List.of());
        }
        List<Slot> free = availability.getSlots(serviceCode, day, now);
        List<SlotLine> lines = SlotCalculator.pickEvenly(free, MAX_SLOTS_SHOWN).stream().map(this::line).toList();
        lines.forEach(l -> outputs.add(l.time()));
        return new SlotsResult(null, day.toString(), lines);
    }

    @Tool(name = "hold_slot", description = "Aparta un horario para el cliente (no lo confirma). Úsalo solo cuando el cliente ya dejó claros el servicio, el día y la hora, "
            + "y con un slotId que te dio get_available_slots. El sistema le mostrará el resumen y él confirmará con un botón.")
    public synchronized HoldResult holdSlot(
            @ToolParam(description = "Código del servicio") String serviceCode,
            @ToolParam(description = "El slotId exacto que devolvió get_available_slots") String slotId) {
        if (sealed || calls.incrementAndGet() > MAX_CALLS) {
            return new HoldResult("NO_DISPONIBLE", null);
        }
        if (held != null) {
            return new HoldResult("YA_APARTADO", "Ya apartaste un horario en este turno.");
        }
        Instant startsAt;
        try {
            startsAt = Instant.parse(String.valueOf(slotId));
        } catch (DateTimeParseException e) {
            return new HoldResult("SLOT_INVALIDO", null);
        }
        if (catalog.findActiveByCode(String.valueOf(serviceCode)).isEmpty()) {
            return new HoldResult("SERVICIO_DESCONOCIDO", null);
        }
        // checked again against the live availability: the model can only hold a time the backend would offer
        LocalDate day = Formats.localParts(startsAt, zone).date();
        boolean offered = availability.getSlots(serviceCode, day, now).stream().anyMatch(s -> s.startsAt().equals(startsAt));
        if (!offered) {
            return new HoldResult("SLOT_NO_DISPONIBLE", "Ese horario ya no está libre. Consulta get_available_slots otra vez.");
        }
        try {
            held = booking.createHold(customerId, serviceCode, startsAt, customerName, now);
            return new HoldResult("APARTADO", "Horario apartado. El sistema le muestra el resumen al cliente. NO digas que la cita está agendada ni confirmada.");
        } catch (SlotTakenException | SlotNotAvailableException e) {
            return new HoldResult("SLOT_NO_DISPONIBLE", "Ese horario ya no está libre. Consulta get_available_slots otra vez.");
        } catch (ActiveLimitReachedException e) {
            return new HoldResult("LIMITE_DE_CITAS", "El cliente ya tiene el máximo de citas activas.");
        } catch (CustomerNameRequiredException e) {
            return new HoldResult("FALTA_NOMBRE", null);
        } catch (CustomerBlockedException e) {
            // never explain: the customer must not learn why (RN-43)
            return new HoldResult("NO_DISPONIBLE", null);
        }
    }

    @Tool(name = "not_understood", description = "Úsalo cuando el mensaje del cliente no tiene que ver con agendar una cita, o no puedes ayudarle con estas herramientas. "
            + "Después no escribas nada: el sistema le mostrará el menú.")
    public synchronized String notUnderstood() {
        notUnderstood = true;
        return "OK";
    }

    // ---------------------------------------------------------------- read by the assistant service, never by the model

    /** The hold made this turn, if any. */
    public synchronized Optional<AppointmentEntity> held() {
        return Optional.ofNullable(held);
    }

    public synchronized boolean saidNotUnderstood() {
        return notUnderstood;
    }

    public List<String> outputs() {
        return outputs;
    }

    /** After this no tool call has any effect: a model that is still running when the turn gave up cannot hold a slot later. */
    public synchronized Optional<AppointmentEntity> seal() {
        sealed = true;
        return Optional.ofNullable(held);
    }

    private SlotLine line(Slot slot) {
        return new SlotLine(slot.startsAt().toString(), Formats.formatTime12(slot.time().getHour() * 60 + slot.time().getMinute()));
    }
}
