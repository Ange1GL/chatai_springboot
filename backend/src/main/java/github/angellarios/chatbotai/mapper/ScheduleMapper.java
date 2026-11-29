package github.angellarios.chatbotai.mapper;

import github.angellarios.chatbotai.dto.request.UpsertHoursRequest;
import github.angellarios.chatbotai.dto.response.DayHoursResponse;
import github.angellarios.chatbotai.dto.response.TimeBlockResponse;
import github.angellarios.chatbotai.model.BusinessHoursEntity;
import github.angellarios.chatbotai.model.TimeBlockEntity;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

@Component
public class ScheduleMapper {

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    public DayHoursResponse toResponse(BusinessHoursEntity hours) {
        return new DayHoursResponse(
                hours.getWeekday(),
                format(hours.getOpensAt()),
                format(hours.getClosesAt()),
                format(hours.getBreakStartsAt()),
                format(hours.getBreakEndsAt()));
    }

    /** Writes only the scalar columns; the weekday is the key. */
    public BusinessHoursEntity toEntity(short weekday, UpsertHoursRequest request) {
        BusinessHoursEntity hours = new BusinessHoursEntity();
        hours.setWeekday(weekday);
        hours.setOpensAt(LocalTime.parse(request.opensAt()));
        hours.setClosesAt(LocalTime.parse(request.closesAt()));
        hours.setBreakStartsAt(request.breakStartsAt() == null ? null : LocalTime.parse(request.breakStartsAt()));
        hours.setBreakEndsAt(request.breakEndsAt() == null ? null : LocalTime.parse(request.breakEndsAt()));
        return hours;
    }

    public TimeBlockResponse toResponse(TimeBlockEntity block) {
        return new TimeBlockResponse(block.getId(), block.getStartsAt(), block.getEndsAt(), block.getReason());
    }

    private static String format(LocalTime time) {
        return time == null ? null : time.format(HHMM);
    }
}
