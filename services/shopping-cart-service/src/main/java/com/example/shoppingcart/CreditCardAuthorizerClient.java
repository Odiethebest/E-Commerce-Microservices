package com.example.shoppingcart;

import io.swagger.client.ApiClient;
import io.swagger.client.ApiException;
import io.swagger.client.ApiResponse;
import io.swagger.client.api.PaymentsApi;
import io.swagger.client.model.ProcessPaymentRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CreditCardAuthorizerClient {

    private final PaymentsApi paymentsApi;

    public CreditCardAuthorizerClient(@Value("${cca.base-url:http://localhost:8082}") String ccaBaseUrl) {
        ApiClient apiClient = new ApiClient();
        apiClient.updateBaseUri(ccaBaseUrl);
        this.paymentsApi = new PaymentsApi(apiClient);
    }

    public ApiResponse<Void> authorize(String creditCardNumber) throws ApiException {
        ProcessPaymentRequest request = new ProcessPaymentRequest();
        request.setCreditCardNumber(creditCardNumber);
        return paymentsApi.processPaymentWithHttpInfo(request);
    }
}
