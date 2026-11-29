package co.fumigaplagas.platform.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

class ValidationErrorHandlerTest {

    @RestController
    static class Probe {
        @PostMapping("/solo-post")
        void post() {}

        @GetMapping("/falla")
        void fail() { throw new IllegalStateException("boom"); }
    }

    MockMvc mvc = MockMvcBuilders.standaloneSetup(new Probe()).setControllerAdvice(new ValidationErrorHandler()).build();

    @Test
    void wrongMethodIs405NotA500() throws Exception {
        mvc.perform(get("/solo-post"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void realFailureIsStill500() throws Exception {
        mvc.perform(get("/falla"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }
}
