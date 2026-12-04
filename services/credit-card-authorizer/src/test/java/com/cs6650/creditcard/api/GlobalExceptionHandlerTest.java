package com.cs6650.creditcard.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A malformed request is a 400 INVALID_FORMAT, which shopping-cart-service
 * treats as final. A 500 would make it retry the payment, then report the
 * authorizer as unavailable.
 */
@SpringBootTest(properties = "app.credit-card.approval-rate=1.0")
@AutoConfigureMockMvc
class GlobalExceptionHandlerTest {

    private static final String AUTHORIZE = "/credit-card-authorizer/authorize";

    @Autowired
    private MockMvc mvc;

    @Test
    void anInvalidCardNumberKeepsItsFieldMessage() throws Exception {
        expectError(mvc.perform(post(AUTHORIZE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credit_card_number\":\"1234\"}")),
                400, "INVALID_FORMAT")
                .andExpect(jsonPath("$.message")
                        .value("Invalid credit card format. Expected format: XXXX-XXXX-XXXX-XXXX"));
    }

    @Test
    void aMalformedJsonBodyIsA400() throws Exception {
        expectError(mvc.perform(post(AUTHORIZE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credit_card_number\": ")),
                400, "INVALID_FORMAT");
    }

    @Test
    void aMissingBodyIsA400() throws Exception {
        expectError(mvc.perform(post(AUTHORIZE).contentType(MediaType.APPLICATION_JSON)), 400, "INVALID_FORMAT");
    }

    @Test
    void anUnknownRouteIsA404() throws Exception {
        expectError(mvc.perform(get("/no-such-route")), 404, "NOT_FOUND");
    }

    @Test
    void anUnsupportedMethodIsA405WithAllowHeader() throws Exception {
        expectError(mvc.perform(get(AUTHORIZE)), 405, "METHOD_NOT_ALLOWED")
                .andExpect(header().string("Allow", notNullValue()));
    }

    @Test
    void anUnsupportedContentTypeIsA415() throws Exception {
        expectError(mvc.perform(post(AUTHORIZE)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("1234-5678-9012-3456")),
                415, "UNSUPPORTED_MEDIA_TYPE");
    }

    private static ResultActions expectError(ResultActions result, int status, String code) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.message", notNullValue()))
                .andExpect(jsonPath("$.timestamp", notNullValue()));
    }
}
