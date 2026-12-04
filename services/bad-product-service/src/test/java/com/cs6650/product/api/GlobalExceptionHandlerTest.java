package com.cs6650.product.api;

import com.cs6650.product.service.ProductService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Client mistakes are 4xx in the shared error schema; only real server faults are 500. */
@SpringBootTest(properties = "app.product.error-rate=0.0")
@AutoConfigureMockMvc
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mvc;

    @MockBean
    private ProductService productService;

    @Test
    void aFailedFieldRuleKeepsItsMessage() throws Exception {
        expectError(mvc.perform(post("/product")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Lamp\",\"description\":\"Desk lamp\",\"price\":-1,\"quantity\":1}")),
                400, "VALIDATION_ERROR")
                .andExpect(jsonPath("$.message").value("Price must be positive"));
    }

    @Test
    void aMalformedJsonBodyIsA400() throws Exception {
        expectError(mvc.perform(post("/product")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": ")),
                400, "VALIDATION_ERROR");
    }

    @Test
    void aNonNumericProductIdIsA400() throws Exception {
        expectError(mvc.perform(get("/products/not-a-number")), 400, "VALIDATION_ERROR");
    }

    @Test
    void anUnknownRouteIsA404() throws Exception {
        expectError(mvc.perform(get("/no-such-route")), 404, "NOT_FOUND");
    }

    @Test
    void anUnsupportedMethodIsA405WithAllowHeader() throws Exception {
        expectError(mvc.perform(put("/product")), 405, "METHOD_NOT_ALLOWED")
                .andExpect(header().string("Allow", notNullValue()));
    }

    @Test
    void anUnsupportedContentTypeIsA415() throws Exception {
        expectError(mvc.perform(post("/product")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("Lamp")),
                415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void anUnexpectedFailureIsA500WithoutInternalDetails() throws Exception {
        when(productService.getProductById(anyLong())).thenThrow(new IllegalStateException("db password is hunter2"));

        expectError(mvc.perform(get("/products/1")), 500, "INTERNAL_ERROR")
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
