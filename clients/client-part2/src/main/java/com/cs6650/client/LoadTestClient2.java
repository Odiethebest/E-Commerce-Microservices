package com.cs6650.client;

import io.swagger.client.model.Product;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-threaded load test client (Part 2).
 * Same as Part 1 but records per-request latency data and computes
 * mean/median/p99/min/max after the test completes.
 * Also writes all records to a CSV file for throughput plotting.
 *
 * Usage: java LoadTestClient2 [numThreads] [serverUrl]
 */
public class LoadTestClient2 {

    private static final int TOTAL_REQUESTS = 200000;
    private static final int QUEUE_CAPACITY = 5000;

    public static void main(String[] args) throws InterruptedException {
        int numThreads = args.length > 0 ? Integer.parseInt(args[0]) : 32;
        String basePath = args.length > 1 ? args[1] : "http://localhost:8080/api";

        System.out.println("=== Load Test Client (Part 2) ===");
        System.out.println("Server:          " + basePath);
        System.out.println("Threads:         " + numThreads);
        System.out.println("Total requests:  " + TOTAL_REQUESTS);
        System.out.println("Starting...");

        BlockingQueue<Product> queue = new LinkedBlockingQueue<>(QUEUE_CAPACITY);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        int requestsPerThread = TOTAL_REQUESTS / numThreads;
        int remainder = TOTAL_REQUESTS % numThreads;

        // Each poster gets its own record list (no lock contention)
        ProductPoster2[] posters = new ProductPoster2[numThreads];
        Thread[] consumerThreads = new Thread[numThreads];

        long startTime = System.currentTimeMillis();

        // Start producer
        Thread producerThread = new Thread(new ProductGenerator(queue, TOTAL_REQUESTS));
        producerThread.start();

        // Start consumers
        for (int i = 0; i < numThreads; i++) {
            int requests = requestsPerThread + (i < remainder ? 1 : 0);
            List<RequestRecord> records = new ArrayList<>(requests);
            posters[i] = new ProductPoster2(queue, requests, basePath,
                    successCount, failCount, records);
            consumerThreads[i] = new Thread(posters[i]);
            consumerThreads[i].start();
        }

        // Wait for all consumers
        for (Thread t : consumerThreads) {
            t.join();
        }
        producerThread.join();

        long endTime = System.currentTimeMillis();
        long wallTime = endTime - startTime;

        // Collect all records from all threads
        List<RequestRecord> allRecords = new ArrayList<>(TOTAL_REQUESTS);
        for (ProductPoster2 p : posters) {
            allRecords.addAll(p.getRecords());
        }

        // Compute statistics
        double throughput = (double) TOTAL_REQUESTS / (wallTime / 1000.0);
        long[] latencies = allRecords.stream().mapToLong(r -> r.latency).toArray();
        Arrays.sort(latencies);

        long sum = 0;
        for (long l : latencies) sum += l;
        double mean = (double) sum / latencies.length;
        long median = latencies[latencies.length / 2];
        long p99 = latencies[(int) (latencies.length * 0.99)];
        long min = latencies[0];
        long max = latencies[latencies.length - 1];

        // Print Part 1 results
        System.out.println("\n=== Part 1 Results ===");
        System.out.println("Successful requests: " + successCount.get());
        System.out.println("Failed requests:     " + failCount.get());
        System.out.println("Wall time:           " + wallTime + " ms");
        System.out.println("Throughput:          " + String.format("%.2f", throughput) + " req/sec");

        // Print Part 2 statistics
        System.out.println("\n=== Part 2 Statistics ===");
        System.out.println("Mean response time:   " + String.format("%.2f", mean) + " ms");
        System.out.println("Median response time: " + median + " ms");
        System.out.println("P99 response time:    " + p99 + " ms");
        System.out.println("Min response time:    " + min + " ms");
        System.out.println("Max response time:    " + max + " ms");
        System.out.println("=========================");

        // Write CSV file for throughput plotting
        writeCsv(allRecords);
        System.out.println("Records written to records.csv");
    }

    /**
     * Write all request records to a CSV file.
     * Format: startTime,requestType,latency,responseCode
     */
    private static void writeCsv(List<RequestRecord> records) {
        try (PrintWriter pw = new PrintWriter(new FileWriter("records.csv"))) {
            pw.println("startTime,requestType,latency,responseCode");
            for (RequestRecord r : records) {
                pw.println(r.toCsv());
            }
        } catch (IOException e) {
            System.err.println("Failed to write CSV: " + e.getMessage());
        }
    }
}