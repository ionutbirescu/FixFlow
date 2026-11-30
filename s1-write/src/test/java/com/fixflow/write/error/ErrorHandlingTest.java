package com.fixflow.write.error;

import com.fixflow.write.TestTokens;
import com.fixflow.write.TestcontainersConfiguration;
import com.fixflow.write.user.UserRepository;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every error, whatever causes it, comes back as the standard {@code ErrorResponse} JSON. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ErrorHandlingTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestTokens tokens;

    @MockitoSpyBean
    private UserRepository users;

    @Test
    void anUnknownPathIs404() throws Exception {
        expectErrorJson(mvc.perform(get("/nothing-here").header(HttpHeaders.AUTHORIZATION, tokens.manager())), 404, "/nothing-here");
    }

    @Test
    void aWrongMethodIs405() throws Exception {
        // With a token: only POST /auth/login is open to anonymous callers
        expectErrorJson(mvc.perform(get("/auth/login").header(HttpHeaders.AUTHORIZATION, tokens.technician())), 405, "/auth/login")
                .andExpect(jsonPath("$.message").value("Method 'GET' is not supported."));
    }

    @Test
    void aWrongContentTypeIs415() throws Exception {
        expectErrorJson(mvc.perform(post("/auth/login").contentType(MediaType.TEXT_PLAIN).content("tech1")), 415, "/auth/login");
    }

    @Test
    void aJsonBodyForTheUploadIs415() throws Exception {
        expectErrorJson(mvc.perform(post("/reports").header(HttpHeaders.AUTHORIZATION, tokens.technician())
                .contentType(MediaType.APPLICATION_JSON).content("{}")), 415, "/reports");
    }

    @Test
    void anUnexpectedExceptionIs500WithoutDetails() throws Exception {
        doThrow(new IllegalStateException("connection pool exhausted: secret internals")).when(users).findByUsername(anyString());
        try {
            expectErrorJson(mvc.perform(login()), 500, "/auth/login")
                    .andExpect(jsonPath("$.message").value(ApiExceptionHandler.INTERNAL_ERROR))
                    .andExpect(content().string(not(containsString("secret internals"))));
        } finally {
            reset(users);
        }
    }

    @Test
    void aConstraintTheDatabaseRefusedIs409() throws Exception {
        doThrow(new DataIntegrityViolationException("duplicate key")).when(users).findByUsername(anyString());
        try {
            expectErrorJson(mvc.perform(login()), 409, "/auth/login")
                    .andExpect(jsonPath("$.message").value("The change conflicts with existing data"));
        } finally {
            reset(users);
        }
    }

    @Test
    void theErrorPageAlsoAnswersWithTheJson() throws Exception {
        // What the servlet container calls for an error outside Spring MVC, e.g. a request the firewall rejected
        expectErrorJson(mvc.perform(get("/error")
                .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 400)
                .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/machines//x")), 400, "/machines//x")
                .andExpect(jsonPath("$.message").value("Bad Request"));
        expectErrorJson(mvc.perform(get("/error")
                .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/reports")), 500, "/reports")
                .andExpect(jsonPath("$.message").value(ApiExceptionHandler.INTERNAL_ERROR));
    }

    private static ResultActions expectErrorJson(ResultActions result, int status, String path) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.error").isString())
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.path").value(path));
    }

    private static org.springframework.test.web.servlet.RequestBuilder login() {
        return post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"tech1\",\"password\":\"fixflow\"}");
    }
}
