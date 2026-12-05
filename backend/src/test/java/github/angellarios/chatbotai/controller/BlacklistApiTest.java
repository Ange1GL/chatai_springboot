package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.CustomerEntity;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.CustomerRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/** RN-38..RN-40, RN-45: the admin manages the blocked numbers; every change is audited. */
class BlacklistApiTest extends ApiTestSupport {

    @Autowired
    CustomerRepository customers;

    UserEntity adminUser;
    String admin;

    @BeforeEach
    void setUp() throws Exception {
        resetShop();
        jdbc.execute("truncate table blocked_customer restart identity cascade");
        adminUser = createUser(UserRole.ADMIN, "owner@example.com");
        admin = bearer(login("owner@example.com").accessToken());
    }

    private MvcResult block(String body) throws Exception {
        return mvc.perform(json(post("/admin/blacklist").header("Authorization", admin), body)).andReturn();
    }

    private static String body(String phone, String reason) {
        return "{\"phone\":\"" + phone + "\",\"reason\":\"" + reason + "\"}";
    }

    @Test
    void addsANumberInCanonicalFormWithTheInternalReason() throws Exception {
        mvc.perform(json(post("/admin/blacklist").header("Authorization", admin),
                "{\"phone\":\"+52 (1) 55 1234-5678\",\"name\":\"  Juan Pérez \",\"reason\":\"  No se presentó 3 veces \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.phone").value("+525512345678"))         // the Mexican mobile marker is folded away
                .andExpect(jsonPath("$.name").value("Juan Pérez"))
                .andExpect(jsonPath("$.reason").value("No se presentó 3 veces"))
                .andExpect(jsonPath("$.customerId").doesNotExist())
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
    }

    @Test
    void linksAnExistingCustomerWhateverFormOfTheNumberItWasStoredIn() throws Exception {
        CustomerEntity c = new CustomerEntity();
        c.setWaNumber("5215512345678"); // stored the way WhatsApp sent it, with the extra 1
        c = customers.saveAndFlush(c);
        mvc.perform(json(post("/admin/blacklist").header("Authorization", admin), body("+52 55 1234 5678", "abuso")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.customerId").value(c.getId()));
    }

    @Test
    void theSameNumberTypedDifferentlyIsAlreadyBlocked() throws Exception {
        assertThat(block(body("+5215512345678", "uno")).getResponse().getStatus()).isEqualTo(201);
        MvcResult duplicate = block(body("+52 55 1234 5678", "dos"));
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(duplicate, "$.code")).isEqualTo("ALREADY_BLOCKED");
        assertThat(jdbc.queryForObject("select count(*) from blocked_customer", Integer.class)).isEqualTo(1);
    }

    @Test
    void tenSimultaneousRequestsForTheSameNumberCreateExactlyOneBlock() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> statuses = new CopyOnWriteArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    statuses.add(block(body("+5215599990000", "carrera")).getResponse().getStatus());
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertThat(statuses.stream().filter(s -> s == 201)).hasSize(1);
        assertThat(statuses.stream().filter(s -> s == 409)).hasSize(9);
    }

    @Test
    void refusesBadNumbersMissingReasonsAndUnknownFields() throws Exception {
        String[] bad = {
                "{\"phone\":\"abc\",\"reason\":\"x\"}", "{\"phone\":\"55 1234 5678\",\"reason\":\"x\"}", "{\"phone\":\"1234567\",\"reason\":\"x\"}", "{\"phone\":\"1234567890123456\",\"reason\":\"x\"}",
                "{\"phone\":\"555-12<script>\",\"reason\":\"x\"}", "{\"reason\":\"x\"}", "{\"phone\":\"+5215512345678\"}",
                "{\"phone\":\"+5215512345678\",\"reason\":\"\"}", "{\"phone\":\"+5215512345678\",\"reason\":\"   \"}",
                "{\"phone\":\"+5215512345678\",\"reason\":\"x\",\"removedAt\":null}", "{\"phone\":\"+5215512345678\",\"reason\":\"" + "x".repeat(501) + "\"}"
        };
        for (String payload : bad) {
            assertThat(block(payload).getResponse().getStatus()).as(payload).isEqualTo(400);
        }
        assertThat(jdbc.queryForObject("select count(*) from blocked_customer", Integer.class)).isZero();
    }

    @Test
    void removesANumberAtOnceAndKeepsItAsHistoryAndCanBlockItAgain() throws Exception {
        int id = JsonPath.read(block(body("+5215512345678", "uno")).getResponse().getContentAsString(), "$.id");
        mvc.perform(delete("/admin/blacklist/" + id).header("Authorization", admin)).andExpect(status().isNoContent());
        mvc.perform(get("/admin/blacklist").header("Authorization", admin)).andExpect(jsonPath("$.items.length()").value(0));
        assertThat(jdbc.queryForObject("select removed_at is not null from blocked_customer where blocked_customer_id = ?", Boolean.class, id)).isTrue();

        mvc.perform(delete("/admin/blacklist/" + id).header("Authorization", admin)).andExpect(status().isNotFound());   // already removed
        assertThat(block(body("+5215512345678", "otra vez")).getResponse().getStatus()).isEqualTo(201);                 // a second block is allowed
        assertThat(jdbc.queryForObject("select count(*) from blocked_customer", Integer.class)).isEqualTo(2);
        mvc.perform(delete("/admin/blacklist/999999").header("Authorization", admin)).andExpect(status().isNotFound());
        mvc.perform(delete("/admin/blacklist/abc").header("Authorization", admin)).andExpect(status().isBadRequest());
    }

    @Test
    void listsOnlyActiveEntriesInPagesOrderedByPhoneWithoutRepeatsOrGaps() throws Exception {
        int toRemove = 0;
        for (int i = 1; i <= 6; i++) {
            MvcResult added = block(body("+5255000000" + i + "0", "motivo " + i));
            if (i == 3) {
                toRemove = JsonPath.read(added.getResponse().getContentAsString(), "$.id");
            }
        }
        mvc.perform(delete("/admin/blacklist/" + toRemove).header("Authorization", admin)).andExpect(status().isNoContent());

        List<String> seen = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 10; page++) {
            var request = get("/admin/blacklist").header("Authorization", admin).param("limit", "2");
            if (cursor != null) {
                request = request.param("cursor", cursor);
            }
            MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
            List<String> phones = JsonPath.read(result.getResponse().getContentAsString(), "$.items[*].phone");
            seen.addAll(phones);
            cursor = JsonPath.read(result.getResponse().getContentAsString(), "$.nextCursor");
            if (cursor == null) {
                break;
            }
        }
        assertThat(seen).hasSize(5).doesNotHaveDuplicates().isSorted();
        mvc.perform(get("/admin/blacklist").header("Authorization", admin).param("limit", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/blacklist").header("Authorization", admin).param("cursor", "abc")).andExpect(status().isBadRequest());
    }

    @Test
    void everyAddAndRemoveIsAuditedWithTheUserWhoDidIt() throws Exception {
        int id = JsonPath.read(block(body("+5215512345678", "uno")).getResponse().getContentAsString(), "$.id");
        mvc.perform(delete("/admin/blacklist/" + id).header("Authorization", admin)).andExpect(status().isNoContent());

        List<Map<String, Object>> rows = jdbc.queryForList("select action, actor_user_id, blocked_customer_id, details->>'phone' as phone from blacklist_audit_log order by blacklist_audit_log_id");
        assertThat(rows).extracting(r -> r.get("action")).containsExactly("ADD", "REMOVE");
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("actor_user_id")).isEqualTo(adminUser.getId());
            assertThat(((Number) r.get("blocked_customer_id")).intValue()).isEqualTo(id);
            assertThat(r.get("phone")).isEqualTo("+525512345678");
        });
    }

    @Test
    void aFailedRequestLeavesNoAuditRow() throws Exception {
        block(body("+5215512345678", "uno"));
        block(body("+5215512345678", "duplicado")); // 409
        assertThat(jdbc.queryForObject("select count(*) from blacklist_audit_log", Integer.class)).isEqualTo(1);
    }

    @Test
    void theEndpointsNeedALoginAndAreOpenToBothProfiles() throws Exception {
        mvc.perform(get("/admin/blacklist")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/admin/blacklist"), body("+5215512345678", "x"))).andExpect(status().isUnauthorized());
        mvc.perform(delete("/admin/blacklist/1")).andExpect(status().isUnauthorized());

        createUser(UserRole.SUPERADMIN, "boss@example.com");
        String superadmin = bearer(login("boss@example.com").accessToken());
        mvc.perform(json(post("/admin/blacklist").header("Authorization", superadmin), body("+5215512345678", "x"))).andExpect(status().isCreated());
    }
}
