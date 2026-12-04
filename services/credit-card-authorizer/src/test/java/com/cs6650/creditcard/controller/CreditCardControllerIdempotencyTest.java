package com.cs6650.creditcard.controller;

import com.cs6650.creditcard.service.ApprovalPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A retried payment must not be authorized twice. */
@SpringBootTest
@AutoConfigureMockMvc
class CreditCardControllerIdempotencyTest {

    private static final String CARD = "1234-5678-9012-3456";

    @Autowired
    private MockMvc mvc;

    @MockBean
    private ApprovalPolicy approvalPolicy;

    @Test
    void aRetryWithTheSameKeyGetsTheFirstDecisionInsteadOfASecondAuthorization() throws Exception {
        when(approvalPolicy.approve()).thenReturn(true, false);

        authorize("retry-1", CARD).andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
        authorize("retry-1", CARD).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("Authorized"));

        verify(approvalPolicy, times(1)).approve();
    }

    @Test
    void aDeclineIsReplayedToo() throws Exception {
        when(approvalPolicy.approve()).thenReturn(false, true);

        authorize("decline-1", CARD).andExpect(status().isPaymentRequired());
        authorize("decline-1", CARD).andExpect(status().isPaymentRequired())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.code").value("DECLINED"));
    }

    @Test
    void aNewKeyIsANewAuthorization() throws Exception {
        when(approvalPolicy.approve()).thenReturn(false, true);

        authorize("first-attempt", CARD).andExpect(status().isPaymentRequired());
        authorize("second-attempt", CARD).andExpect(status().isOk());
    }

    @Test
    void requestsWithoutAKeyAreEachAuthorized() throws Exception {
        when(approvalPolicy.approve()).thenReturn(true, false);

        authorize(null, CARD).andExpect(status().isOk());
        authorize(null, CARD).andExpect(status().isPaymentRequired());
    }

    @Test
    void aKeyReusedWithAnotherCardIsA422() throws Exception {
        when(approvalPolicy.approve()).thenReturn(true);

        authorize("reused", CARD).andExpect(status().isOk());
        authorize("reused", "9999-8888-7777-6666").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        verify(approvalPolicy, times(1)).approve();
    }

    @Test
    void anEmptyOrOverlongKeyIsA400() throws Exception {
        authorize(" ", CARD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FORMAT"));
        authorize("k".repeat(256), CARD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FORMAT"));
    }

    private ResultActions authorize(String idempotencyKey, String card) throws Exception {
        var request = post("/credit-card-authorizer/authorize")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"credit_card_number\":\"" + card + "\"}");
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(request);
    }
}
