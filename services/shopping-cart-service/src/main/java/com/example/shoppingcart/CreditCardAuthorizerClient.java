package com.example.shoppingcart;

import com.example.shoppingcart.api.ServiceException;
import io.swagger.client.ApiClient;
import io.swagger.client.ApiException;
import io.swagger.client.ApiResponse;
import io.swagger.client.api.PaymentsApi;
import io.swagger.client.model.ProcessPaymentRequest;
import com.example.shoppingcart.external.PaymentAuthorizer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class CreditCardAuthorizerClient implements PaymentAuthorizer {

    private final PaymentsApi paymentsApi;
    private final int retryMaxAttempts;
    private final long retryInitialBackoffMs;
    private final long retryMaxBackoffMs;

    @Autowired
    public CreditCardAuthorizerClient(
            @Value("${app.cca.base-url:${cca.base-url:http://localhost:8082}}") String ccaBaseUrl,
            @Value("${app.cca.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${app.cca.read-timeout-ms:2000}") int readTimeoutMs,
            @Value("${app.cca.retry.max-attempts:3}") int retryMaxAttempts,
            @Value("${app.cca.retry.initial-backoff-ms:100}") long retryInitialBackoffMs,
            @Value("${app.cca.retry.max-backoff-ms:500}") long retryMaxBackoffMs) {
        this(
                buildPaymentsApi(ccaBaseUrl, connectTimeoutMs, readTimeoutMs),
                retryMaxAttempts,
                retryInitialBackoffMs,
                retryMaxBackoffMs
        );
    }

    CreditCardAuthorizerClient(
            PaymentsApi paymentsApi,
            int retryMaxAttempts,
            long retryInitialBackoffMs,
            long retryMaxBackoffMs) {
        this.paymentsApi = paymentsApi;
        this.retryMaxAttempts = Math.max(1, retryMaxAttempts);
        this.retryInitialBackoffMs = Math.max(0L, retryInitialBackoffMs);
        this.retryMaxBackoffMs = Math.max(this.retryInitialBackoffMs, retryMaxBackoffMs);
    }

    private static PaymentsApi buildPaymentsApi(String ccaBaseUrl, int connectTimeoutMs, int readTimeoutMs) {
        ApiClient apiClient = new ApiClient();
        apiClient.updateBaseUri(ccaBaseUrl);
        apiClient.setConnectTimeout(Duration.ofMillis(Math.max(1, connectTimeoutMs)));
        apiClient.setReadTimeout(Duration.ofMillis(Math.max(1, readTimeoutMs)));
        return new PaymentsApi(apiClient);
    }

    /**
     * Retries go out with the same {@code idempotencyKey}, so a retry after a timeout gets the
     * decision on the request that timed out instead of a second authorization.
     */
    @Override
    public Result authorize(String creditCardNumber, String idempotencyKey) {
        ProcessPaymentRequest request = new ProcessPaymentRequest().creditCardNumber(creditCardNumber);

        int attempt = 1;
        while (true) {
            try {
                ApiResponse<Void> response = paymentsApi.processPaymentWithHttpInfo(request, idempotencyKey);
                if (response.getStatusCode() == 200) {
                    return Result.APPROVED;
                }
                return Result.DECLINED;
            } catch (ApiException ex) {
                if (ex.getCode() == 400) {
                    return Result.INVALID_FORMAT;
                }
                if (ex.getCode() == 402) {
                    return Result.DECLINED;
                }
                if (ex.getCode() == 422) {
                    // IDEMPOTENCY_KEY_REUSED: a final answer about the key, so not retried.
                    return Result.KEY_REUSED;
                }
                if (shouldRetry(ex, attempt)) {
                    sleepBeforeRetry(attempt);
                    attempt++;
                    continue;
                }
                throw new ServiceException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "CCA_UNAVAILABLE",
                        "Credit card authorizer is unavailable"
                );
            } catch (Exception ex) {
                if (shouldRetry(ex, attempt)) {
                    sleepBeforeRetry(attempt);
                    attempt++;
                    continue;
                }
                throw new ServiceException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "CCA_UNAVAILABLE",
                        "Credit card authorizer is unavailable"
                );
            }
        }
    }

    private boolean shouldRetry(Exception ex, int attempt) {
        if (attempt >= retryMaxAttempts) {
            return false;
        }
        if (ex instanceof ApiException apiException) {
            return apiException.getCode() == 0 || apiException.getCode() >= 500;
        }
        return true;
    }

    private void sleepBeforeRetry(int attempt) {
        long candidate = retryInitialBackoffMs * (1L << Math.max(0, attempt - 1));
        long sleepMs = Math.min(candidate, retryMaxBackoffMs);
        if (sleepMs <= 0) {
            return;
        }
        try {
            Thread.sleep(sleepMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new ServiceException(HttpStatus.SERVICE_UNAVAILABLE, "CCA_UNAVAILABLE", "Retry interrupted");
        }
    }
}
