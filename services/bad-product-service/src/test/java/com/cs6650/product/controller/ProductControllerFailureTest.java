package com.cs6650.product.controller;

import com.cs6650.product.api.ApiError;
import com.cs6650.product.dto.Product;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "app.product.error-rate=1.0"
)
class ProductControllerFailureTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void createProductReturns503WhenErrorRateIsOne() {
        Product request = new Product(null, "Mouse", "Wireless mouse", 39.9, 5);
        ResponseEntity<ApiError> response = restTemplate.postForEntity("/product", request, ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("SERVICE_UNAVAILABLE");
    }
}
