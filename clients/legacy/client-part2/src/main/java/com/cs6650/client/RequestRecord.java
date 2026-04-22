package com.cs6650.client;

/**
 * Immutable record for a single HTTP request's timing data.
 * Each consumer thread collects these in a local list (no synchronization needed).
 */
public class RequestRecord {
    public final long startTime;   // epoch millis
    public final String requestType;
    public final long latency;     // millis
    public final int responseCode;

    public RequestRecord(long startTime, String requestType, long latency, int responseCode) {
        this.startTime = startTime;
        this.requestType = requestType;
        this.latency = latency;
        this.responseCode = responseCode;
    }

    public String toCsv() {
        return startTime + "," + requestType + "," + latency + "," + responseCode;
    }
}