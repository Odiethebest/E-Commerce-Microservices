package com.example.shoppingcart;

import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.PaymentAuthorizer;
import io.swagger.client.ApiException;
import io.swagger.client.ApiResponse;
import io.swagger.client.api.PaymentsApi;
import io.swagger.client.model.ProcessPaymentRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CreditCardAuthorizerClientTest {

    @Test
    void retriesTransientFailureAndEventuallyApproves() {
        StubPaymentsApi paymentsApi = new StubPaymentsApi();
        paymentsApi.enqueueException(new ApiException(503, "temporary error"));
        paymentsApi.enqueueResponse(new ApiResponse<>(200, Map.of()));

        CreditCardAuthorizerClient client = new CreditCardAuthorizerClient(paymentsApi, 3, 0, 0);

        PaymentAuthorizer.Result result = client.authorize("1234-5678-9012-3456", "key-1");
        assertEquals(PaymentAuthorizer.Result.APPROVED, result);
        assertEquals(2, paymentsApi.calls());
    }

    @Test
    void doesNotRetryValidationError() {
        StubPaymentsApi paymentsApi = new StubPaymentsApi();
        paymentsApi.enqueueException(new ApiException(400, "invalid format"));

        CreditCardAuthorizerClient client = new CreditCardAuthorizerClient(paymentsApi, 3, 0, 0);

        PaymentAuthorizer.Result result = client.authorize("bad-card", "key-1");
        assertEquals(PaymentAuthorizer.Result.INVALID_FORMAT, result);
        assertEquals(1, paymentsApi.calls());
    }

    @Test
    void aKeyTheAuthorizerHoldsForAnotherCardIsReportedWithoutRetrying() {
        StubPaymentsApi paymentsApi = new StubPaymentsApi();
        paymentsApi.enqueueException(new ApiException(422, "IDEMPOTENCY_KEY_REUSED"));

        CreditCardAuthorizerClient client = new CreditCardAuthorizerClient(paymentsApi, 3, 0, 0);

        assertEquals(PaymentAuthorizer.Result.KEY_REUSED, client.authorize("1234-5678-9012-3456", "key-1"));
        assertEquals(1, paymentsApi.calls());
    }

    @Test
    void throwsServiceUnavailableAfterRetryExhausted() {
        StubPaymentsApi paymentsApi = new StubPaymentsApi();
        paymentsApi.enqueueException(new ApiException(503, "temporary error"));
        paymentsApi.enqueueException(new ApiException(503, "temporary error"));

        CreditCardAuthorizerClient client = new CreditCardAuthorizerClient(paymentsApi, 2, 0, 0);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> client.authorize("1234-5678-9012-3456", "key-1"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
        assertEquals("CCA_UNAVAILABLE", ex.getCode());
        assertEquals(2, paymentsApi.calls());
    }

    @Test
    void everyRetryOfOnePaymentSendsItsIdempotencyKey() {
        StubPaymentsApi paymentsApi = new StubPaymentsApi();
        paymentsApi.enqueueException(new ApiException(0, "read timed out"));
        paymentsApi.enqueueException(new ApiException(503, "temporary error"));
        paymentsApi.enqueueResponse(new ApiResponse<>(200, Map.of()));

        CreditCardAuthorizerClient client = new CreditCardAuthorizerClient(paymentsApi, 3, 0, 0);

        assertEquals(PaymentAuthorizer.Result.APPROVED, client.authorize("1234-5678-9012-3456", "cart-7-payment"));
        assertEquals(List.of("cart-7-payment", "cart-7-payment", "cart-7-payment"), paymentsApi.idempotencyKeys);
    }

    private static final class StubPaymentsApi extends PaymentsApi {
        private final Queue<Object> scriptedResults = new ArrayDeque<>();
        private int calls;
        private final List<String> idempotencyKeys = new ArrayList<>();

        void enqueueResponse(ApiResponse<Void> response) {
            scriptedResults.add(response);
        }

        void enqueueException(ApiException exception) {
            scriptedResults.add(exception);
        }

        int calls() {
            return calls;
        }

        @Override
        @SuppressWarnings("unchecked")
        public ApiResponse<Void> processPaymentWithHttpInfo(ProcessPaymentRequest processPaymentRequest,
                                                            String idempotencyKey) throws ApiException {
            calls++;
            idempotencyKeys.add(idempotencyKey);
            Object next = scriptedResults.remove();
            if (next instanceof ApiException apiException) {
                throw apiException;
            }
            return (ApiResponse<Void>) next;
        }
    }
}
