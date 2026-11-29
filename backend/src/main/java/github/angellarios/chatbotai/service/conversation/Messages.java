package github.angellarios.chatbotai.service.conversation;

import static github.angellarios.chatbotai.service.conversation.Formats.fit;
import static github.angellarios.chatbotai.service.conversation.Formats.formatDayLong;
import static github.angellarios.chatbotai.service.conversation.Formats.formatDayShort;
import static github.angellarios.chatbotai.service.conversation.Formats.formatPrice;
import static github.angellarios.chatbotai.service.conversation.Formats.formatTime12;

import github.angellarios.chatbotai.client.whatsapp.ListRow;
import github.angellarios.chatbotai.client.whatsapp.ReplyButton;
import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Everything the bot says, in Mexican Spanish: short, friendly, few emojis (RN-31). Services are shown with name and price
 * only, never the duration (RN-01): the catalog type given here has no duration field. Builders are pure.
 */
public final class Messages {

    /** WhatsApp list rows: 10 at most in total, including the "other" rows we add. */
    public static final int MAX_OFFERED_SLOTS = 9;
    /** Of those, the ones closest to the time the customer asked for; the rest are spread over the day. */
    public static final int NEAREST_OFFERED_SLOTS = 4;
    public static final int MAX_OFFERED_DAYS = 8;

    private Messages() {
    }

    /** The ids that travel inside buttons and list rows, and come back when the customer taps. */
    public static final class Ids {
        public static final String SERVICE_PREFIX = "svc:";
        public static final String DAY_PREFIX = "day:";
        public static final String SLOT_PREFIX = "slot:";
        public static final String CONFIRM_YES = "confirm:yes";
        public static final String CONFIRM_CHANGE = "confirm:change";
        public static final String CONFIRM_CANCEL = "confirm:cancel";
        public static final String RESTART = "menu:restart";
        public static final String OTHER_DAY = "menu:other-day";
        public static final String MY_APPOINTMENTS = "menu:my-appointments";
        public static final String APPOINTMENT_PREFIX = "appt:";
        public static final String MANAGE_RESCHEDULE = "manage:reschedule";
        public static final String MANAGE_CANCEL = "manage:cancel";
        public static final String MANAGE_BACK = "manage:back";
        public static final String CANCEL_YES = "cancel:yes";
        public static final String CANCEL_NO = "cancel:no";

        private Ids() {
        }

        public static String appointment(Long id) {
            return APPOINTMENT_PREFIX + id;
        }

        public static String service(String code) {
            return SERVICE_PREFIX + code;
        }

        public static String day(LocalDate date) {
            return DAY_PREFIX + date;
        }

        public static String slot(Instant startsAt) {
            return SLOT_PREFIX + startsAt;
        }
    }

    public static String firstName(String name) {
        return name.trim().split("\\s+")[0];
    }

    public static BotReply namePrompt(String shopName) {
        return BotReply.text("¡Hola! 👋 Soy el asistente de " + shopName + ". Antes de empezar, ¿con qué nombre agendo tu cita?");
    }

    public static BotReply nameRetry() {
        return BotReply.text("No alcancé a leer tu nombre. ¿Cómo te llamas?");
    }

    /** The services as a list, name and price only. A list has at most 10 rows in total. */
    public static BotReply catalogMenu(String intro, List<CatalogItemResponse> items) {
        return catalogMenu(intro, items, false);
    }

    /** RN-35: with {@code hasAppointments} the last row is "Mis citas" (it replaces a service row if the list is full). */
    public static BotReply catalogMenu(String intro, List<CatalogItemResponse> items, boolean hasAppointments) {
        List<ListRow> rows = new ArrayList<>(items.stream().limit(hasAppointments ? 9 : 10)
                .map(item -> new ListRow(Ids.service(item.code()), fit(item.name(), 24), fit(formatPrice(item.price(), item.currency()), 72)))
                .toList());
        if (hasAppointments) {
            rows.add(new ListRow(Ids.MY_APPOINTMENTS, "Mis citas"));
        }
        return BotReply.list(intro, "Ver servicios", rows);
    }

    /** One upcoming appointment of the customer, for the "my appointments" list. */
    public record UpcomingAppointment(Long id, String serviceName, LocalDate date, int minutes) {
    }

    /** RN-35: the customer's upcoming appointments (at most 9) and the way back to the services. */
    public static BotReply myAppointments(List<UpcomingAppointment> appointments) {
        List<ListRow> rows = new ArrayList<>(appointments.stream().limit(9)
                .map(a -> new ListRow(Ids.appointment(a.id()), fit(a.serviceName(), 24), fit(formatDayLong(a.date()) + " · " + formatTime12(a.minutes()), 72)))
                .toList());
        rows.add(new ListRow(Ids.RESTART, "Agendar una cita"));
        return BotReply.list("Estas son tus próximas citas. Elige la que quieras cambiar o cancelar:", "Ver mis citas", rows);
    }

    /** What can be done with one appointment; after the cut-off only "back" (RN-35). */
    public static BotReply appointmentActions(AppointmentSummary summary, boolean mayChange, int minHours) {
        if (!mayChange) {
            return BotReply.buttons("Tu cita:\n" + details(summary) + "\n\n" + Texts.tooLate(minHours), List.of(new ReplyButton(Ids.MANAGE_BACK, "Volver")));
        }
        return BotReply.buttons("Tu cita:\n" + details(summary) + "\n\n¿Qué quieres hacer?",
                List.of(new ReplyButton(Ids.MANAGE_RESCHEDULE, "Reprogramar"), new ReplyButton(Ids.MANAGE_CANCEL, "Cancelar cita"), new ReplyButton(Ids.MANAGE_BACK, "Volver")));
    }

    /** RN-35: cancelling asks for confirmation first. */
    public static BotReply cancelQuestion(AppointmentSummary summary) {
        return BotReply.buttons("¿Seguro que quieres cancelar esta cita?\n" + details(summary),
                List.of(new ReplyButton(Ids.CANCEL_YES, "Sí, cancelar"), new ReplyButton(Ids.CANCEL_NO, "No, conservarla")));
    }

    public static BotReply appointmentCancelled(AppointmentSummary summary) {
        return BotReply.text("Listo, tu cita quedó cancelada y el horario ya está libre:\n" + details(summary) + "\n\nCuando quieras agendar otra, escríbeme 👋");
    }

    public static String greeting(String shopName, String customerName) {
        return "¡Hola " + firstName(customerName) + "! 👋 Soy el asistente de " + shopName + ". ¿Qué te gustaría agendar?";
    }

    public static BotReply dayMenu(CatalogItemResponse service, List<LocalDate> days, LocalDate today) {
        String price = formatPrice(service.price(), service.currency());
        List<ListRow> rows = new ArrayList<>(days.stream().limit(MAX_OFFERED_DAYS).map(d -> new ListRow(Ids.day(d), fit(formatDayShort(d, today), 24))).toList());
        rows.add(new ListRow(Ids.RESTART, "Cambiar servicio"));
        return BotReply.list(service.name() + " (" + price + "). ¿Qué día te gustaría venir?\nTambién puedes escribirlo, por ejemplo \"mañana\" o \"15 de diciembre\".", "Ver días", rows);
    }

    /** One offered start time. */
    public record OfferedSlot(Instant startsAt, int minutes) {
    }

    public static BotReply slotMenu(LocalDate date, List<OfferedSlot> slots) {
        List<ListRow> rows = new ArrayList<>(slots.stream().limit(MAX_OFFERED_SLOTS).map(s -> new ListRow(Ids.slot(s.startsAt()), formatTime12(s.minutes()))).toList());
        rows.add(new ListRow(Ids.OTHER_DAY, "Otro día"));
        return BotReply.list(formatDayLong(date) + ". Estos horarios están disponibles:\nSi prefieres otra hora, escríbela (por ejemplo \"4 pm\").", "Ver horarios", rows);
    }

    /** What the customer sees about one appointment: the snapshot taken when it was held (RN-04), never today's catalog. */
    public record AppointmentSummary(String serviceName, int price, String currency, LocalDate date, int minutes, String customerName) {
    }

    private static String details(AppointmentSummary s) {
        return String.join("\n",
                "✂️ " + s.serviceName(),
                "📅 " + formatDayLong(s.date()) + ", " + formatTime12(s.minutes()),
                "💵 " + formatPrice(s.price(), s.currency()),
                "👤 " + s.customerName());
    }

    /** RN-09: service, price, date, time and name before anything is confirmed; RN-10: pay at the shop. */
    public static BotReply confirmationSummary(AppointmentSummary summary, int holdMinutes) {
        return BotReply.buttons(
                "Revisa tu cita:\n" + details(summary) + "\n\nEl pago es directamente en la barbería. Tengo tu lugar apartado por " + holdMinutes + " minutos.",
                List.of(new ReplyButton(Ids.CONFIRM_YES, "Confirmar"), new ReplyButton(Ids.CONFIRM_CHANGE, "Cambiar"), new ReplyButton(Ids.CONFIRM_CANCEL, "Cancelar")));
    }

    public static BotReply bookingConfirmed(AppointmentSummary summary) {
        return BotReply.text("¡Listo, " + firstName(summary.customerName()) + "! Tu cita quedó confirmada:\n" + details(summary)
                + "\n\nRecuerda que el pago es en la barbería. ¡Te esperamos! 💈");
    }

    /** The fixed lines of the bot. */
    public static final class Texts {
        public static final String OFF_TOPIC = "Solo puedo ayudarte a agendar tu cita en la barbería.";
        public static final String ASK_SERVICE = "¿Qué te gustaría agendar?";
        public static final String NOT_UNDERSTOOD = "No logré entenderte 🙈. Mejor elige una opción:";
        public static final String RESTART = "Claro, empecemos de nuevo.";
        public static final String CHANGE_SERVICE = "Sin problema.";
        public static final String NO_DAYS = "Por ahora no tengo horarios disponibles. Intenta de nuevo más tarde 🙏";
        public static String noSlotsIn(DayPart part) {
            return "Ese día no tengo horarios " + part.label() + ". Estos son los que tengo:";
        }

        public static final String NO_SLOTS = "Ese día no tengo horarios disponibles.";
        public static final String SLOT_TAKEN = "Ese horario ya no está disponible 😕. Estos son los más cercanos:";
        public static final String SLOT_NOT_AVAILABLE = "Ese horario no está disponible. Estos son los que tengo:";
        public static final String NO_EXACT_TIME = "Ese horario ya está ocupado 😕. Los más cercanos son:";
        public static final String HOLD_EXPIRED = "Se acabó el tiempo para confirmar y liberé el horario. Estos son los disponibles:";
        public static final String NOTHING_BOOKED = "Listo, no agendé nada. Cuando quieras agendar, escríbeme 👋";
        public static final String CATALOG_EMPTY = "Por ahora no tengo servicios disponibles. Intenta de nuevo más tarde 🙏";
        public static final String TECHNICAL_PROBLEM = "Tuve un problema técnico. ¿Me escribes de nuevo en un momento? 🙏";
        public static final String NAME_FALLBACK = "Cliente";

        public static final String NO_UPCOMING = "No tienes citas próximas.";
        public static final String APPOINTMENT_GONE = "Esa cita ya no está activa.";
        public static final String KEPT = "Perfecto, tu cita sigue en pie 👍";
        public static final String RESCHEDULE_ABORTED = "Listo, no cambié nada: tu cita original sigue en pie 👍";
        public static final String RESCHEDULE_REVIEW = "Tu cita actual sigue en pie hasta que confirmes la nueva.";
        public static final String RESCHEDULED = "Tu cita anterior quedó cancelada.";
        public static final String SERVICE_NOT_AVAILABLE = "Ese servicio ya no está disponible para reprogramar. Comunícate directamente con la barbería, por favor.";

        private Texts() {
        }

        /** RN-35: later than the cut-off only the shop can change it. */
        public static String tooLate(int minHours) {
            return "Ya faltan menos de " + minHours + " horas para tu cita, así que no puedo cambiarla desde aquí. Comunícate directamente con la barbería, por favor.";
        }

        public static String rescheduleIntro(AppointmentSummary current) {
            return "Vamos a mover tu cita del " + formatDayLong(current.date()).toLowerCase() + " a las " + formatTime12(current.minutes()) + ". " + RESCHEDULE_REVIEW;
        }

        public static String activeLimit(int limit) {
            return "Ya tienes " + limit + " citas activas. Cuando termine una, podrás agendar otra.";
        }

        public static String nameSaved(String name) {
            return "Gracias, " + firstName(name) + ". ¿Qué te gustaría agendar?";
        }
    }
}
