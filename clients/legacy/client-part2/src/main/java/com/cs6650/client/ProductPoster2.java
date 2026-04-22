package com.cs6650.client;

import io.swagger.client.ApiClient;
import io.swagger.client.ApiException;
import io.swagger.client.ApiResponse;
import io.swagger.client.api.ProductApi;
import io.swagger.client.model.Product;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Consumer thread for Part 2. Same as ProductPoster but also records
 * timing data for each request in a thread-local list.
 *
 * Key design: each thread writes to its OWN ArrayList (no locking needed).
 * Records are collected after all threads finish.
 */
public class ProductPoster2 implements Runnable {

    private static final int MAX_RETRIES = 5;

    private final BlockingQueue<Product> queue;
    private final int requestsToSend;
    private final String basePath;
    private final AtomicInteger successCount;
    private final AtomicInteger failCount;
    private final List<RequestRecord> records;

    public ProductPoster2(BlockingQueue<Product> queue, int requestsToSend,
                          String basePath, AtomicInteger successCount,
                          AtomicInteger failCount, List<RequestRecord> records) {
        this.queue = queue;
        this.requestsToSend = requestsToSend;
        this.basePath = basePath;
        this.successCount = successCount;
        this.failCount = failCount;
        this.records = records;
    }

    /**
     * Returns the thread-local list of records after thread completes.
     */
    public List<RequestRecord> getRecords() {
        return records;
    }

    @Override
    public void run() {
        ApiClient apiClient = new ApiClient();
        apiClient.updateBaseUri(basePath);
        ProductApi productApi = new ProductApi(apiClient);

        for (int i = 0; i < requestsToSend; i++) {
            try {
                Product product = queue.take();

                long start = System.currentTimeMillis();
                int responseCode = sendWithRetry(productApi, product);
                long end = System.currentTimeMillis();
                long latency = end - start;

                if (responseCode == 201) {
                    successCount.incrementAndGet();
                } else {
                    failCount.incrementAndGet();
                }

                // Record to thread-local list (no lock needed)
                records.add(new RequestRecord(start, "POST", latency, responseCode));

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * Send with retry. Returns the response code of the final attempt.
     * 201 = success, anything else after MAX_RETRIES = failure.
     */
    private int sendWithRetry(ProductApi productApi, Product product) {
        int lastCode = -1;
        for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
            try {
                ApiResponse<?> resp = productApi.createProductWithHttpInfo(product);
                return resp.getStatusCode();
            } catch (ApiException e) {
                lastCode = e.getCode();
                if (lastCode < 400 || lastCode >= 600) {
                    return lastCode; // unexpected error, don't retry
                }
                // 4XX/5XX: retry
            }
        }
        System.err.println("Request failed after " + MAX_RETRIES + " retries. Code: " + lastCode);
        return lastCode;
    }
}