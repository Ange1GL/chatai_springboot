package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.dto.request.CreateTimeBlockRequest;
import github.angellarios.chatbotai.dto.request.UpsertHoursRequest;
import github.angellarios.chatbotai.dto.response.DayHoursResponse;
import github.angellarios.chatbotai.dto.response.TimeBlockPageResponse;
import github.angellarios.chatbotai.dto.response.TimeBlockResponse;
import github.angellarios.chatbotai.exception.BadRequestException;
import github.angellarios.chatbotai.exception.ResourceNotFoundException;
import github.angellarios.chatbotai.mapper.ScheduleMapper;
import github.angellarios.chatbotai.model.BusinessHoursEntity;
import github.angellarios.chatbotai.model.TimeBlockEntity;
import github.angellarios.chatbotai.repository.BusinessHoursRepository;
import github.angellarios.chatbotai.repository.TimeBlockRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-14, RN-20: opening hours per weekday (shop time zone) and manual blocks. */
@Service
public class ScheduleService {

    private static final Duration MAX_BLOCK = Duration.ofDays(90);

    private final BusinessHoursRepository hours;
    private final TimeBlockRepository blocks;
    private final ScheduleMapper mapper;
    private final Clock clock;

    public ScheduleService(BusinessHoursRepository hours, TimeBlockRepository blocks, ScheduleMapper mapper, Clock clock) {
        this.hours = hours;
        this.blocks = blocks;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<DayHoursResponse> listHours() {
        return hours.findAllByOrderByWeekdayAsc().stream().map(mapper::toResponse).toList();
    }

    /** Hours of one weekday, or empty when the shop is closed that day. */
    @Transactional(readOnly = true)
    public java.util.Optional<DayHoursResponse> findHours(short weekday) {
        return hours.findById(weekday).map(mapper::toResponse);
    }

    /** A weekday without a row is a closed day: this sets (or replaces) the hours of one weekday. */
    @Transactional
    public DayHoursResponse setHours(short weekday, UpsertHoursRequest request) {
        BusinessHoursEntity saved = hours.saveAndFlush(mapper.toEntity(weekday, request));
        return mapper.toResponse(saved);
    }

    @Transactional
    public void closeDay(short weekday) {
        if (!hours.existsById(weekday)) {
            throw new ResourceNotFoundException("Opening hours for that weekday");
        }
        hours.deleteById(weekday);
    }

    @Transactional
    public TimeBlockResponse createBlock(CreateTimeBlockRequest request) {
        // Postgres keeps microseconds: cut the extra digits so what we return is exactly what is stored
        Instant startsAt = request.startsAt().toInstant().truncatedTo(ChronoUnit.MICROS);
        Instant endsAt = request.endsAt().toInstant().truncatedTo(ChronoUnit.MICROS);
        if (!endsAt.isAfter(startsAt)) {
            throw new BadRequestException("INVALID_TIME_BLOCK", "endsAt must be after startsAt");
        }
        if (Duration.between(startsAt, endsAt).compareTo(MAX_BLOCK) > 0) {
            throw new BadRequestException("INVALID_TIME_BLOCK", "A block cannot exceed " + MAX_BLOCK.toDays() + " days");
        }
        if (!endsAt.isAfter(clock.instant())) {
            throw new BadRequestException("INVALID_TIME_BLOCK", "The block must end in the future");
        }
        TimeBlockEntity block = new TimeBlockEntity();
        block.setStartsAt(startsAt);
        block.setEndsAt(endsAt);
        block.setReason(request.reason() == null ? null : request.reason().trim());
        return mapper.toResponse(blocks.saveAndFlush(block));
    }

    /** Blocks that have not ended, ordered by start, keyset-paged on (starts_at, id). The cursor is "&lt;instant&gt;|&lt;id&gt;". */
    @Transactional(readOnly = true)
    public TimeBlockPageResponse listBlocks(int limit, String cursor) {
        Instant now = clock.instant();
        List<TimeBlockEntity> rows;
        if (cursor == null) {
            rows = blocks.findUpcoming(now, Limit.of(limit + 1));
        } else {
            int bar = cursor.indexOf('|');
            try {
                rows = blocks.findUpcomingAfter(now, Instant.parse(cursor.substring(0, bar)), Long.valueOf(cursor.substring(bar + 1)), Limit.of(limit + 1));
            } catch (RuntimeException e) {
                throw new BadRequestException("INVALID_CURSOR", "Invalid cursor");
            }
        }
        List<TimeBlockEntity> page = rows.subList(0, Math.min(limit, rows.size()));
        String next = rows.size() > limit ? page.getLast().getStartsAt() + "|" + page.getLast().getId() : null;
        return new TimeBlockPageResponse(page.stream().map(mapper::toResponse).toList(), next);
    }

    @Transactional
    public void removeBlock(Long id) {
        if (!blocks.existsById(id)) {
            throw new ResourceNotFoundException("Time block");
        }
        blocks.deleteById(id);
    }
}

