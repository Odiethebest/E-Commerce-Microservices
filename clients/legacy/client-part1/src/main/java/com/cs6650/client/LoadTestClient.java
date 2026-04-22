package com.cs6650.client;

import io.swagger.client.model.Product;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-threaded load test client that sends 200K POST requests
 * using a producer-consumer pattern.
 *
 * Usage: java LoadTestClient [numThreads] [serverUrl]
 * Defaults: 32 threads, localhost:8080
 */
public class LoadTestClient {

    private static final int TOTAL_REQUESTS = 200000;
    private static final int QUEUE_CAPACITY = 5000; // bounded queue to limit memory

    public static void main(String[] args) throws InterruptedException {
        // Parse command line args
        int numThreads = args.length > 0 ? Integer.parseInt(args[0]) : 32;
        String basePath = args.length > 1 ? args[1] : "http://localhost:8080/api";

        System.out.println("=== Load Test Client (Part 1) ===");
        System.out.println("Server:          " + basePath);
        System.out.println("Threads:         " + numThreads);
        System.out.println("Total requests:  " + TOTAL_REQUESTS);
        System.out.println("Starting...");

        // Shared queue between producer and consumers
        BlockingQueue<Product> queue = new LinkedBlockingQueue<>(QUEUE_CAPACITY);

        // Shared counters (thread-safe)
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        // Calculate requests per thread (distribute evenly)
        int requestsPerThread = TOTAL_REQUESTS / numThreads;
        int remainder = TOTAL_REQUESTS % numThreads;

        // Record start time
        long startTime = System.currentTimeMillis();

        // Start the producer thread
        Thread producerThread = new Thread(new ProductGenerator(queue, TOTAL_REQUESTS));
        producerThread.start();

        // Start consumer threads
        Thread[] consumerThreads = new Thread[numThreads];
        for (int i = 0; i < numThreads; i++) {
            // Give the first 'remainder' threads one extra request
            int requests = requestsPerThread + (i < remainder ? 1 : 0);
            consumerThreads[i] = new Thread(new ProductPoster(
                    queue, requests, basePath, successCount, failCount));
            consumerThreads[i].start();
        }

        // Wait for all consumers to finish
        for (Thread t : consumerThreads) {
            t.join();
        }

        // Wait for producer to finish (should already be done)
        producerThread.join();

        // Record end time
        long endTime = System.currentTimeMillis();
        long wallTime = endTime - startTime;

        // Print results
        double throughput = (double) TOTAL_REQUESTS / (wallTime / 1000.0);

        System.out.println("\n=== Results ===");
        System.out.println("Successful requests: " + successCount.get());
        System.out.println("Failed requests:     " + failCount.get());
        System.out.println("Wall time:           " + wallTime + " ms");
        System.out.println("Throughput:          " + String.format("%.2f", throughput) + " req/sec");
        System.out.println("================");
    }
}