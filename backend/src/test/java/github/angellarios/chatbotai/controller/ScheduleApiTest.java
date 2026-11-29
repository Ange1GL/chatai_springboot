package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.TimeBlockEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.TimeBlockRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/** RN-14, RN-20: opening hours per weekday and manual blocks. */
class ScheduleApiTest extends ApiTestSupport {

    @Autowired
    TimeBlockRepository blockRepository;

    String admin;

    @BeforeEach
    void setUp() throws Exception {
        resetShop();
        createUser(UserRole.ADMIN, "owner@example.com");
        admin = bearer(login("owner@example.com").accessToken());
    }

    // ---------------------------------------------------------------- hours

    @Test
    void theSeedOpensMondayToSaturdayFromTenToTwentyAndLeavesSundayClosed() throws Exception {
        MvcResult result = mvc.perform(get("/admin/hours").header("Authorization", admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6)).andReturn();
        List<Integer> weekdays = JsonPath.read(result.getResponse().getContentAsString(), "$[*].weekday");
        assertThat(weekdays).containsExactly(1, 2, 3, 4, 5, 6);
        mvc.perform(get("/admin/hours").header("Authorization", admin))
                .andExpect(jsonPath("$[0].opensAt").value("10:00")).andExpect(jsonPath("$[0].closesAt").value("20:00"))
                .andExpect(jsonPath("$[0].breakStartsAt").doesNotExist());
    }

    @Test
    void setsHoursWithABreakAndCanOpenSunday() throws Exception {
        mvc.perform(json(put("/admin/hours/3").header("Authorization", admin),
                "{\"opensAt\":\"09:30\",\"closesAt\":\"19:00\",\"breakStartsAt\":\"14:00\",\"breakEndsAt\":\"15:00\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.weekday").value(3))
                .andExpect(jsonPath("$.opensAt").value("09:30")).andExpect(jsonPath("$.breakStartsAt").value("14:00"))
                .andExpect(jsonPath("$.breakEndsAt").value("15:00"));
        mvc.perform(json(put("/admin/hours/0").header("Authorization", admin), "{\"opensAt\":\"11:00\",\"closesAt\":\"15:00\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/admin/hours").header("Authorization", admin)).andExpect(jsonPath("$.length()").value(7));
        // replacing without a break clears the old one
        mvc.perform(json(put("/admin/hours/3").header("Authorization", admin), "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.breakStartsAt").doesNotExist());
    }

    @Test
    void refusesHoursThatDoNotMakeSense() throws Exception {
        String[] bad = {
                "{\"opensAt\":\"20:00\",\"closesAt\":\"10:00\"}",                                                    // closes before opening
                "{\"opensAt\":\"10:00\",\"closesAt\":\"10:00\"}",
                "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\",\"breakStartsAt\":\"14:00\"}",                         // one break time only
                "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\",\"breakStartsAt\":\"15:00\",\"breakEndsAt\":\"14:00\"}", // break ends first
                "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\",\"breakStartsAt\":\"09:00\",\"breakEndsAt\":\"11:00\"}", // break outside
                "{\"opensAt\":\"9:00\",\"closesAt\":\"20:00\"}",                                                      // not HH:MM
                "{\"opensAt\":\"25:00\",\"closesAt\":\"26:00\"}",
                "{\"opensAt\":\"10:00\"}",
                "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\",\"lunch\":true}"
        };
        for (String body : bad) {
            mvc.perform(json(put("/admin/hours/2").header("Authorization", admin), body)).andExpect(status().isBadRequest());
        }
        mvc.perform(json(put("/admin/hours/7").header("Authorization", admin), "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\"}")).andExpect(status().isBadRequest());
        mvc.perform(json(put("/admin/hours/-1").header("Authorization", admin), "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\"}")).andExpect(status().isBadRequest());
        mvc.perform(json(put("/admin/hours/mon").header("Authorization", admin), "{\"opensAt\":\"10:00\",\"closesAt\":\"20:00\"}")).andExpect(status().isBadRequest());
        // the stored hours did not change
        mvc.perform(get("/admin/hours").header("Authorization", admin)).andExpect(jsonPath("$[1].opensAt").value("10:00")).andExpect(jsonPath("$[1].breakStartsAt").doesNotExist());
    }

    @Test
    void closesADayAndRefusesToCloseAClosedOne() throws Exception {
        mvc.perform(delete("/admin/hours/6").header("Authorization", admin)).andExpect(status().isNoContent());
        mvc.perform(get("/admin/hours").header("Authorization", admin)).andExpect(jsonPath("$.length()").value(5));
        mvc.perform(delete("/admin/hours/6").header("Authorization", admin)).andExpect(status().isNotFound());
        mvc.perform(delete("/admin/hours/0").header("Authorization", admin)).andExpect(status().isNotFound());
        mvc.perform(delete("/admin/hours/9").header("Authorization", admin)).andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- time blocks

    private static String block(Instant from, Instant to, String reason) {
        return "{\"startsAt\":\"" + from + "\",\"endsAt\":\"" + to + "\"" + (reason == null ? "" : ",\"reason\":\"" + reason + "\"") + "}";
    }

    private static final Instant TOMORROW = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);

    @Test
    void createsABlockAndConvertsTheOffsetToUtc() throws Exception {
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin),
                "{\"startsAt\":\"2031-06-01T10:00:00-06:00\",\"endsAt\":\"2031-06-01T14:00:00-06:00\",\"reason\":\"  Dentista \"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.startsAt").value("2031-06-01T16:00:00Z")).andExpect(jsonPath("$.endsAt").value("2031-06-01T20:00:00Z"))
                .andExpect(jsonPath("$.reason").value("Dentista"));
    }

    @Test
    void refusesBlocksThatAreBackwardsTooLongOrAlreadyOver() throws Exception {
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), block(TOMORROW.plusSeconds(3600), TOMORROW, null))).andExpect(status().isBadRequest());
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), block(TOMORROW, TOMORROW, null))).andExpect(status().isBadRequest());
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), block(TOMORROW, TOMORROW.plus(91, ChronoUnit.DAYS), null)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TIME_BLOCK"));
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin),
                block(Instant.now().minus(3, ChronoUnit.DAYS), Instant.now().minus(2, ChronoUnit.DAYS), null))).andExpect(status().isBadRequest());
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), "{\"startsAt\":\"tomorrow\",\"endsAt\":\"later\"}")).andExpect(status().isBadRequest());
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), "{\"startsAt\":\"2031-06-01T10:00:00Z\"}")).andExpect(status().isBadRequest());
        assertThat(blockRepository.count()).isZero();
        // a block of exactly 90 days is allowed
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), block(TOMORROW, TOMORROW.plus(90, ChronoUnit.DAYS), "Vacaciones"))).andExpect(status().isCreated());
    }

    @Test
    void listsOnlyBlocksThatHaveNotEndedAndPagesWithoutRepeatsOrGaps() throws Exception {
        TimeBlockEntity over = new TimeBlockEntity();
        over.setStartsAt(Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS));
        over.setEndsAt(Instant.now().minus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS));
        blockRepository.saveAndFlush(over);
        // five upcoming blocks, three of them starting at exactly the same instant
        Instant same = TOMORROW.plus(2, ChronoUnit.DAYS);
        for (int i = 0; i < 3; i++) {
            mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), block(same, same.plus(1, ChronoUnit.HOURS), "same-" + i))).andExpect(status().isCreated());
        }
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), block(TOMORROW, TOMORROW.plus(1, ChronoUnit.HOURS), "first"))).andExpect(status().isCreated());
        mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), block(TOMORROW.plus(5, ChronoUnit.DAYS), TOMORROW.plus(6, ChronoUnit.DAYS), "last"))).andExpect(status().isCreated());

        List<String> reasons = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 10; page++) {
            var request = get("/admin/time-blocks").header("Authorization", admin).param("limit", "2");
            if (cursor != null) {
                request = request.param("cursor", cursor);
            }
            MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
            List<String> pageReasons = JsonPath.read(result.getResponse().getContentAsString(), "$.items[*].reason");
            reasons.addAll(pageReasons);
            cursor = JsonPath.read(result.getResponse().getContentAsString(), "$.nextCursor");
            if (cursor == null) {
                break;
            }
        }
        assertThat(reasons).hasSize(5).doesNotHaveDuplicates();
        assertThat(reasons.getFirst()).isEqualTo("first");
        assertThat(reasons.getLast()).isEqualTo("last");
    }

    @Test
    void keepsOnlyMicrosecondsSoWhatIsReturnedIsWhatIsStored() throws Exception {
        MvcResult result = mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin),
                "{\"startsAt\":\"2031-06-01T10:00:00.123456789Z\",\"endsAt\":\"2031-06-01T11:00:00Z\"}")).andExpect(status().isCreated()).andReturn();
        String returned = JsonPath.read(result.getResponse().getContentAsString(), "$.startsAt");
        Long id = ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.id")).longValue();
        assertThat(blockRepository.findById(id).orElseThrow().getStartsAt()).isEqualTo(Instant.parse(returned)).isEqualTo(Instant.parse("2031-06-01T10:00:00.123456Z"));
    }

    @Test
    void removesABlockAndRefusesUnknownOnesAndBadCursors() throws Exception {
        MvcResult created = mvc.perform(json(post("/admin/time-blocks").header("Authorization", admin), block(TOMORROW, TOMORROW.plus(1, ChronoUnit.HOURS), null))).andReturn();
        Integer id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mvc.perform(delete("/admin/time-blocks/" + id).header("Authorization", admin)).andExpect(status().isNoContent());
        mvc.perform(delete("/admin/time-blocks/" + id).header("Authorization", admin)).andExpect(status().isNotFound());
        mvc.perform(get("/admin/time-blocks").header("Authorization", admin).param("cursor", "garbage")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/time-blocks").header("Authorization", admin).param("limit", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/time-blocks").header("Authorization", admin).param("limit", "101")).andExpect(status().isBadRequest());
    }

    @Test
    void theScheduleEndpointsNeedALogin() throws Exception {
        mvc.perform(get("/admin/hours")).andExpect(status().isUnauthorized());
        mvc.perform(json(put("/admin/hours/1"), "{}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/admin/hours/1")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/admin/time-blocks"), "{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/time-blocks")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/admin/time-blocks/1")).andExpect(status().isUnauthorized());
    }
}
