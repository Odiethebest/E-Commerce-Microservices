package com.cs6650.product.controller;

import com.cs6650.product.api.HealthResponse;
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
        properties = "app.product.error-rate=0.0"
)
class ProductControllerSuccessTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void createThenGetProductWorksWhenErrorRateIsZero() {
        Product request = new Product(null, "Keyboard", "Mechanical keyboard", 99.9, 10);
        ResponseEntity<Product> createResponse = restTemplate.postForEntity("/product", request, Product.class);
        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createResponse.getBody()).isNotNull();
        assertThat(createResponse.getBody().getProductId()).isNotNull();

        Long productId = createResponse.getBody().getProductId();
        ResponseEntity<Product> getResponse = restTemplate.getForEntity("/products/" + productId, Product.class);
        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getResponse.getBody()).isNotNull();
        assertThat(getResponse.getBody().getName()).isEqualTo("Keyboard");
    }

    @Test
    void healthEndpointReturnsUnifiedResponse() {
        ResponseEntity<HealthResponse> response = restTemplate.getForEntity("/health", HealthResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo("UP");
        assertThat(response.getBody().service()).isEqualTo("product-service");
    }
}
