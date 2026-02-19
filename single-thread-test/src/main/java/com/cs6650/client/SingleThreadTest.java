package com.cs6650.client;

import io.swagger.client.ApiClient;
import io.swagger.client.ApiException;
import io.swagger.client.api.ProductApi;
import io.swagger.client.model.Product;

import java.util.Random;

/**
 * Single-threaded test to measure average latency of a single POST request.
 * This serves as a baseline for predicting multi-threaded performance.
 */
public class SingleThreadTest {

    private static final int NUM_REQUESTS = 10000;
    private static final String SKU_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final Random random = new Random();

    public static void main(String[] args) {
        String basePath = args.length > 0 ? args[0] : "http://localhost:8080/api";
        System.out.println("Server: " + basePath);

        // Create API client and set base path
        ApiClient apiClient = new ApiClient();
        apiClient.updateBaseUri(basePath);
        ProductApi productApi = new ProductApi(apiClient);

        int successCount = 0;
        int failCount = 0;

        // Record start time
        long startTime = System.currentTimeMillis();

        for (int i = 0; i < NUM_REQUESTS; i++) {
            Product product = generateRandomProduct();
            try {
                productApi.createProduct(product);
                successCount++;
            } catch (ApiException e) {
                failCount++;
                System.err.println("Request " + i + " failed: " + e.getCode() + " - " + e.getMessage());
            }
        }

        // Record end time
        long endTime = System.currentTimeMillis();
        long wallTime = endTime - startTime;

        // Calculate and print results
        double avgLatency = (double) wallTime / NUM_REQUESTS;
        double throughput = (double) NUM_REQUESTS / (wallTime / 1000.0);

        System.out.println("=== Single Thread Test Results ===");
        System.out.println("Total requests:     " + NUM_REQUESTS);
        System.out.println("Successful:         " + successCount);
        System.out.println("Failed:             " + failCount);
        System.out.println("Wall time:          " + wallTime + " ms");
        System.out.println("Avg latency:        " + String.format("%.2f", avgLatency) + " ms");
        System.out.println("Throughput:          " + String.format("%.2f", throughput) + " req/sec");
        System.out.println("==================================");
        System.out.println("Predicted throughput with N threads: N * " + String.format("%.2f", throughput) + " req/sec");
    }

    /**
     * Generate a random Product following the assignment rules:
     * - productID: 1 to 4,294,967,295 (using int, wrapping to positive)
     * - SKU: 10 random chars from {A-Z, 0-9}
     * - manufacturer: random string
     * - categoryID: 1 to 100,000
     * - weight: 1,000 to 10,000 grams
     * - someOtherID: non-zero unsigned 32-bit int
     */
    private static Product generateRandomProduct() {
        Product p = new Product();
        p.setProductId(random.nextInt(Integer.MAX_VALUE) + 1);
        p.setSku(generateRandomSKU());
        p.setManufacturer("Manufacturer_" + random.nextInt(1000));
        p.setCategoryId(random.nextInt(100000) + 1);
        p.setWeight(random.nextInt(9001) + 1000);
        p.setSomeOtherId(random.nextInt(Integer.MAX_VALUE) + 1);
        return p;
    }

    /**
     * Generate a random 10-character SKU from {A-Z, 0-9}
     */
    private static String generateRandomSKU() {
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            sb.append(SKU_CHARS.charAt(random.nextInt(SKU_CHARS.length())));
        }
        return sb.toString();
    }
}