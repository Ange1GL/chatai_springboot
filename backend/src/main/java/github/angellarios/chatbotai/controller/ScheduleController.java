package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.request.CreateTimeBlockRequest;
import github.angellarios.chatbotai.dto.request.UpsertHoursRequest;
import github.angellarios.chatbotai.dto.response.DayHoursResponse;
import github.angellarios.chatbotai.dto.response.TimeBlockPageResponse;
import github.angellarios.chatbotai.dto.response.TimeBlockResponse;
import github.angellarios.chatbotai.dto.response.CreatedTimeBlockResponse;
import github.angellarios.chatbotai.service.AdminAgendaService;
import github.angellarios.chatbotai.service.ScheduleService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** RN-14, RN-20: the admin manages opening hours and manual blocks. */
@RestController
@RequestMapping("/admin")
public class ScheduleController {

    private final ScheduleService schedule;

    private final AdminAgendaService agenda;

    public ScheduleController(ScheduleService schedule, AdminAgendaService agenda) {
        this.schedule = schedule;
        this.agenda = agenda;
    }

    @GetMapping("/hours")
    public List<DayHoursResponse> listHours() {
        return schedule.listHours();
    }

    /** Sets (or replaces) the hours of one weekday. 0 = Sunday .. 6 = Saturday. */
    @PutMapping("/hours/{weekday}")
    public DayHoursResponse setHours(@PathVariable @Min(0) @Max(6) int weekday, @Valid @RequestBody UpsertHoursRequest request) {
        return schedule.setHours((short) weekday, request);
    }

    /** Marks the weekday as closed. */
    @DeleteMapping("/hours/{weekday}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void closeDay(@PathVariable @Min(0) @Max(6) int weekday) {
        schedule.closeDay((short) weekday);
    }

    @PostMapping("/time-blocks")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedTimeBlockResponse createBlock(@Valid @RequestBody CreateTimeBlockRequest request) {
        return agenda.createBlock(request);       // also reports the appointments the block overlaps
    }

    @GetMapping("/time-blocks")
    public TimeBlockPageResponse listBlocks(
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @RequestParam(required = false) @Pattern(regexp = "^\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z\\|\\d{1,18}$", message = "Invalid cursor") String cursor) {
        return schedule.listBlocks(limit, cursor);
    }

    @DeleteMapping("/time-blocks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeBlock(@PathVariable Long id) {
        schedule.removeBlock(id);
    }
}
