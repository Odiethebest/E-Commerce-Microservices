package com.example.shoppingcart.api;

import com.example.shoppingcart.service.ShoppingCartService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Client mistakes get a 4xx in the shared error schema (docs/runbooks/service-conventions.md);
 * only real server faults get a 500.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mvc;

    @MockBean
    private ShoppingCartService service;

    @Test
    void aNonNumericCartIdIsA400() throws Exception {
        expectError(mvc.perform(get("/shopping-carts/not-a-number")), 400, "VALIDATION_ERROR");
    }

    @Test
    void aMalformedJsonBodyIsA400() throws Exception {
        expectError(mvc.perform(post("/shopping-cart")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customer_id\": ")),
                400, "VALIDATION_ERROR");
    }

    @Test
    void aMissingBodyIsA400() throws Exception {
        expectError(mvc.perform(post("/shopping-cart").contentType(MediaType.APPLICATION_JSON)),
                400, "VALIDATION_ERROR");
    }

    @Test
    void anUnknownRouteIsA404() throws Exception {
        expectError(mvc.perform(get("/no-such-route")), 404, "NOT_FOUND");
    }

    @Test
    void anUnsupportedMethodIsA405WithAllowHeader() throws Exception {
        expectError(mvc.perform(put("/shopping-cart")), 405, "METHOD_NOT_ALLOWED")
                .andExpect(header().string("Allow", notNullValue()));
    }

    @Test
    void anUnsupportedContentTypeIsA415() throws Exception {
        expectError(mvc.perform(post("/shopping-cart")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("customer_id=1")),
                415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void aServiceExceptionKeepsItsStatusAndCode() throws Exception {
        when(service.getCart(anyInt()))
                .thenThrow(new ServiceException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Cart not found"));

        expectError(mvc.perform(get("/shopping-carts/42")), 404, "NOT_FOUND")
                .andExpect(jsonPath("$.message").value("Cart not found"));
    }

    @Test
    void anUnexpectedFailureIsA500WithoutInternalDetails() throws Exception {
        when(service.checkout(anyInt(), any()))
                .thenThrow(new IllegalStateException("db password is hunter2"));

        expectError(mvc.perform(post("/shopping-carts/1/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credit_card_number\": \"1234-5678-9012-3456\"}")),
                500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.message").value("Unexpected server error"));
    }

    private static ResultActions expectError(ResultActions result, int status, String code) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.message", notNullValue()))
                .andExpect(jsonPath("$.timestamp", notNullValue()));
    }
}
