package github.angellarios.chatbotai.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    record Body(String name) {
    }

    @RestController
    static class Probe {
        @GetMapping("/taken")
        String taken() {
            throw new SlotTakenException();
        }

        @GetMapping("/expired")
        String expired() {
            throw new HoldExpiredException();
        }

        @GetMapping("/boom")
        String boom() {
            throw new IllegalStateException("select * from secret_table failed at com.example.Internal");
        }

        @PostMapping("/echo")
        Body echo(@RequestBody Body body) {
            return body;
        }
    }

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Probe()).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void aBusinessErrorBecomesAProblemDetailWithItsStatusAndCode() throws Exception {
        mvc.perform(get("/taken"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("SLOT_TAKEN"))
                .andExpect(jsonPath("$.status").value(409));
        mvc.perform(get("/expired")).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("HOLD_EXPIRED"));
    }

    @Test
    void anUnexpectedErrorIsGenericAndLeaksNothing() throws Exception {
        mvc.perform(get("/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret_table"))))
                .andExpect(content().string(not(containsString("com.example"))));
    }

    @Test
    void badJsonIsAClientErrorNotAServerError() throws Exception {
        mvc.perform(post("/echo").contentType(MediaType.APPLICATION_JSON).content("{\"name\":"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}
