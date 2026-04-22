package com.cs6650.product.controller;

import com.cs6650.product.api.ApiError;
import com.cs6650.product.api.HealthResponse;
import com.cs6650.product.api.RequestTracingFilter;
import com.cs6650.product.dto.Product;
import com.cs6650.product.service.ProductService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.Random;

@RestController
public class ProductController {

    private static final Logger logger = LoggerFactory.getLogger(ProductController.class);
    private static final String SERVICE_NAME = "product-service";
    private final ProductService productService;
    private final Random random = new Random();

    @Value("${app.product.error-rate:${product.service.error-rate:0.5}}")
    private double errorRate;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    /**
     * Create a new product
     * 50% success (201), 50% service unavailable (503)
     */
    @PostMapping("/product")
    public ResponseEntity<?> createProduct(@Valid @RequestBody Product product) {
        logger.info("Received create product request: {}", product.getName());

        // Simulate 50% failure rate with 503
        boolean shouldFail = random.nextDouble() < errorRate;

        if (shouldFail) {
            logger.warn("Simulating service unavailable for product: {}", product.getName());
            ApiError errorResponse = new ApiError(
                    "SERVICE_UNAVAILABLE",
                    "Service temporarily unavailable. Please try again later.",
                    null,
                    MDC.get(RequestTracingFilter.TRACE_ID),
                    OffsetDateTime.now()
            );
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(errorResponse);
        }

        // Create product normally
        Product createdProduct = productService.createProduct(product);
        logger.info("Product created successfully: ID={}", createdProduct.getProductId());
        return ResponseEntity.status(HttpStatus.CREATED).body(createdProduct);
    }

    /**
     * Get product by ID
     * Normal functionality - always works
     */
    @GetMapping("/products/{productId}")
    public ResponseEntity<?> getProduct(@PathVariable Long productId) {
        logger.info("Received get product request: ID={}", productId);

        return productService.getProductById(productId)
                .<ResponseEntity<?>>map(product -> {
                    logger.info("Product found: ID={}", productId);
                    return ResponseEntity.ok(product);
                })
                .orElseGet(() -> {
                    logger.warn("Product not found: ID={}", productId);
                    ApiError errorResponse = new ApiError(
                            "NOT_FOUND",
                            "Product with ID " + productId + " not found",
                            null,
                            MDC.get(RequestTracingFilter.TRACE_ID),
                            OffsetDateTime.now()
                    );
                    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(errorResponse);
                });
    }

    /**
     * Health check endpoint
     * Always returns 200 OK (so ALB thinks the instance is healthy)
     */
    @GetMapping("/health")
    public HealthResponse healthCheck() {
        logger.debug("Health check passed");
        return new HealthResponse("UP", SERVICE_NAME, OffsetDateTime.now());
    }
}
