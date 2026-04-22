package com.cs6650.creditcard.controller;

import com.cs6650.creditcard.api.ApiError;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "app.credit-card.approval-rate=0.0"
)
class CreditCardControllerDeclinedTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void authorizeReturns402WhenApprovalRateIsZero() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<ApiError> response = restTemplate.postForEntity(
                "/credit-card-authorizer/authorize",
                new HttpEntity<>("{\"credit_card_number\":\"1234-5678-9012-3456\"}", headers),
                ApiError.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYMENT_REQUIRED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("DECLINED");
    }
}
