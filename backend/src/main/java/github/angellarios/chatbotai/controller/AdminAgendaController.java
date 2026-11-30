package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.request.CancelAppointmentRequest;
import github.angellarios.chatbotai.dto.request.CreateAppointmentRequest;
import github.angellarios.chatbotai.dto.response.AgendaResponse;
import github.angellarios.chatbotai.dto.response.AppointmentResponse;
import github.angellarios.chatbotai.dto.response.CancellationReasonResponse;
import github.angellarios.chatbotai.service.AdminAgendaService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** RN-51: the owner's agenda and what they do with an appointment. Open to ADMIN and SUPERADMIN (see SecurityConfig). */
@RestController
@RequestMapping("/admin")
public class AdminAgendaController {

    private final AdminAgendaService agenda;

    public AdminAgendaController(AdminAgendaService agenda) {
        this.agenda = agenda;
    }

    /** One day, a week, or up to 31 days, in the shop time zone. Cancelled and expired ones only with {@code includeInactive}. */
    @GetMapping("/agenda")
    public AgendaResponse agenda(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return agenda.agenda(from, to, includeInactive);
    }

    /** The shop books for a customer by phone and name: the slot is held and confirmed at once. 409 if the time is taken. */
    @PostMapping("/appointments")
    @ResponseStatus(HttpStatus.CREATED)
    public AppointmentResponse create(@Valid @RequestBody CreateAppointmentRequest request) {
        return agenda.create(request);
    }

    @GetMapping("/appointments/{id}")
    public AppointmentResponse get(@PathVariable Long id) {
        return agenda.get(id);
    }

    /** Only once the appointment has started. */
    @PostMapping("/appointments/{id}/complete")
    public AppointmentResponse complete(@PathVariable Long id) {
        return agenda.complete(id);
    }

    /** Only once the appointment has started. */
    @PostMapping("/appointments/{id}/no-show")
    public AppointmentResponse noShow(@PathVariable Long id) {
        return agenda.noShow(id);
    }

    /** No cut-off for the shop (RN-35 is for customers); the slot is free at once. The customer is not messaged. The reason is required (RN-56). */
    @PostMapping("/appointments/{id}/cancel")
    public AppointmentResponse cancel(@PathVariable Long id, @Valid @RequestBody CancelAppointmentRequest request) {
        return agenda.cancel(id, request);
    }

    /** RN-56: the fixed list of reasons for the cancel screen (code to send, Spanish label to show). */
    @GetMapping("/cancellation-reasons")
    public List<CancellationReasonResponse> cancellationReasons() {
        return agenda.cancellationReasons();
    }
}
