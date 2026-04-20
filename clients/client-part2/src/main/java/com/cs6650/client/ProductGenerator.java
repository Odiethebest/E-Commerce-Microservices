package com.cs6650.client;

import io.swagger.client.model.Product;

import java.util.Random;
import java.util.concurrent.BlockingQueue;

/**
 * Producer thread that generates random Product objects and places them
 * into a shared BlockingQueue. Runs in a single dedicated thread.
 *
 * Design choices:
 * - Uses a bounded BlockingQueue so it blocks when queue is full,
 *   preventing excessive memory usage.
 * - Consumers never wait because the queue stays populated ahead of demand.
 */
public class ProductGenerator implements Runnable {

    private static final String SKU_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private final BlockingQueue<Product> queue;
    private final int totalProducts;
    private final Random random = new Random();

    public ProductGenerator(BlockingQueue<Product> queue, int totalProducts) {
        this.queue = queue;
        this.totalProducts = totalProducts;
    }

    @Override
    public void run() {
        try {
            for (int i = 0; i < totalProducts; i++) {
                Product p = generateRandomProduct();
                // put() blocks if queue is full - backpressure mechanism
                queue.put(p);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println("ProductGenerator interrupted");
        }
    }

    private Product generateRandomProduct() {
        Product p = new Product();
        p.setProductId(random.nextInt(Integer.MAX_VALUE) + 1);
        p.setSku(generateRandomSKU());
        p.setManufacturer("Manufacturer_" + random.nextInt(1000));
        p.setCategoryId(random.nextInt(100000) + 1);
        p.setWeight(random.nextInt(9001) + 1000);
        p.setSomeOtherId(random.nextInt(Integer.MAX_VALUE) + 1);
        return p;
    }

    private String generateRandomSKU() {
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            sb.append(SKU_CHARS.charAt(random.nextInt(SKU_CHARS.length())));
        }
        return sb.toString();
    }
}
