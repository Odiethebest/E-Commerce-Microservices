package com.example.shoppingcart;

import io.swagger.client.ApiClient;
import io.swagger.client.ApiException;
import io.swagger.client.ApiResponse;
import io.swagger.client.api.PaymentsApi;
import io.swagger.client.model.ProcessPaymentRequest;
import com.example.shoppingcart.external.PaymentAuthorizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CreditCardAuthorizerClient implements PaymentAuthorizer {

    private final PaymentsApi paymentsApi;

    public CreditCardAuthorizerClient(@Value("${app.cca.base-url:${cca.base-url:http://localhost:8082}}") String ccaBaseUrl) {
        ApiClient apiClient = new ApiClient();
        apiClient.updateBaseUri(ccaBaseUrl);
        this.paymentsApi = new PaymentsApi(apiClient);
    }

    @Override
    public Result authorize(String creditCardNumber) {
        ProcessPaymentRequest request = new ProcessPaymentRequest();
        request.setCreditCardNumber(creditCardNumber);
        try {
            ApiResponse<Void> response = paymentsApi.processPaymentWithHttpInfo(request);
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
            throw new IllegalStateException("Failed to call credit-card-authorizer", ex);
        }
    }
}
