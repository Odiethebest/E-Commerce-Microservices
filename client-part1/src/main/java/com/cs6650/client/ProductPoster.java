package com.cs6650.client;

import io.swagger.client.ApiClient;
import io.swagger.client.ApiException;
import io.swagger.client.api.ProductApi;
import io.swagger.client.model.Product;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Consumer thread that takes Product objects from the shared queue
 * and sends POST requests to the server.
 *
 * Each thread creates its own ApiClient instance to avoid
 * thread-safety issues with shared HTTP clients.
 *
 * Retry logic: up to 5 retries on 4XX/5XX errors before
 * counting it as a failed request.
 */
public class ProductPoster implements Runnable {

    private static final int MAX_RETRIES = 5;

    private final BlockingQueue<Product> queue;
    private final int requestsToSend;
    private final String basePath;
    private final AtomicInteger successCount;
    private final AtomicInteger failCount;

    public ProductPoster(BlockingQueue<Product> queue, int requestsToSend,
                         String basePath, AtomicInteger successCount, AtomicInteger failCount) {
        this.queue = queue;
        this.requestsToSend = requestsToSend;
        this.basePath = basePath;
        this.successCount = successCount;
        this.failCount = failCount;
    }

    @Override
    public void run() {
        // Each thread gets its own ApiClient (thread-safe practice)
        ApiClient apiClient = new ApiClient();
        apiClient.updateBaseUri(basePath);
        ProductApi productApi = new ProductApi(apiClient);

        for (int i = 0; i < requestsToSend; i++) {
            try {
                Product product = queue.take(); // blocks if queue is empty
                boolean success = sendWithRetry(productApi, product);
                if (success) {
                    successCount.incrementAndGet();
                } else {
                    failCount.incrementAndGet();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * Send a POST request with up to MAX_RETRIES retries on failure.
     * Returns true if a 201 is received, false if all retries exhausted.
     */
    private boolean sendWithRetry(ProductApi productApi, Product product) {
        for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
            try {
                productApi.createProduct(product);
                return true; // 201 received
            } catch (ApiException e) {
                int code = e.getCode();
                if (code >= 400 && code < 600) {
                    // Retryable error, try again
                    if (attempt == MAX_RETRIES - 1) {
                        System.err.println("Request failed after " + MAX_RETRIES
                                + " retries. Code: " + code);
                    }
                } else {
                    // Unexpected error, don't retry
                    System.err.println("Unexpected error: " + e.getMessage());
                    return false;
                }
            }
        }
        return false;
    }
}