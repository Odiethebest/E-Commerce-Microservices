package com.example.shoppingcart;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Calls kv-node over HTTP, retrying transient failures (network errors, 5xx, 429) with
 * exponential backoff. Timeouts and retry limits are in docs/runbooks/failure-modes.md.
 */
@Component
public class HttpKvClient implements KvClient {

    private final boolean enabled;
    private final String baseUrl;
    private final RestTemplate restTemplate;
    private final int retryMaxAttempts;
    private final long retryInitialBackoffMs;
    private final long retryMaxBackoffMs;

    @Autowired
    public HttpKvClient(
            @Value("${app.kv.enabled:${kv.enabled:false}}") boolean enabled,
            @Value("${app.kv.base-url:${kv.base-url:http://localhost:8080}}") String baseUrl,
            @Value("${app.kv.connect-timeout-ms:500}") int connectTimeoutMs,
            @Value("${app.kv.read-timeout-ms:1000}") int readTimeoutMs,
            @Value("${app.kv.retry.max-attempts:2}") int retryMaxAttempts,
            @Value("${app.kv.retry.initial-backoff-ms:50}") long retryInitialBackoffMs,
            @Value("${app.kv.retry.max-backoff-ms:250}") long retryMaxBackoffMs) {
        this(
                enabled,
                baseUrl,
                createRestTemplate(connectTimeoutMs, readTimeoutMs),
                retryMaxAttempts,
                retryInitialBackoffMs,
                retryMaxBackoffMs
        );
    }

    HttpKvClient(
            boolean enabled,
            String baseUrl,
            RestTemplate restTemplate,
            int retryMaxAttempts,
            long retryInitialBackoffMs,
            long retryMaxBackoffMs) {
        this.enabled = enabled;
        this.baseUrl = baseUrl;
        this.restTemplate = restTemplate;
        this.retryMaxAttempts = Math.max(1, retryMaxAttempts);
        this.retryInitialBackoffMs = Math.max(0L, retryInitialBackoffMs);
        this.retryMaxBackoffMs = Math.max(this.retryInitialBackoffMs, retryMaxBackoffMs);
    }

    private static RestTemplate createRestTemplate(int connectTimeoutMs, int readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Math.max(1, connectTimeoutMs));
        requestFactory.setReadTimeout(Math.max(1, readTimeoutMs));
        return new RestTemplate(requestFactory);
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public Optional<String> get(String key) {
        return withRetry(() -> {
            try {
                ResponseEntity<Map> response = restTemplate.getForEntity(baseUrl + "/kv?key={key}", Map.class, key);
                Map<?, ?> body = response.getBody();
                Object value = body == null ? null : body.get("value");
                return value instanceof String text ? Optional.of(text) : Optional.<String>empty();
            } catch (HttpClientErrorException.NotFound notFound) {
                return Optional.<String>empty();
            }
        });
    }

    @Override
    public void put(String key, String value) {
        withRetry(() -> {
            restTemplate.put(baseUrl + "/kv", Map.of("key", key, "value", value));
            return null;
        });
    }

    private <T> T withRetry(Supplier<T> call) {
        int attempt = 1;
        while (true) {
            try {
                return call.get();
            } catch (RestClientException ex) {
                if (!isRetryable(ex) || attempt >= retryMaxAttempts || !sleepBeforeRetry(attempt)) {
                    throw new KvUnavailableException(attempt, ex);
                }
                attempt++;
            }
        }
    }

    private static boolean isRetryable(RestClientException ex) {
        if (ex instanceof ResourceAccessException || ex instanceof HttpServerErrorException) {
            return true;
        }
        return ex instanceof HttpClientErrorException httpError && httpError.getStatusCode().value() == 429;
    }

    /** False if interrupted: the interrupt is kept and no further attempt is made. */
    private boolean sleepBeforeRetry(int attempt) {
        long candidate = retryInitialBackoffMs * (1L << Math.min(30, Math.max(0, attempt - 1)));
        long sleepMs = Math.min(candidate, retryMaxBackoffMs);
        if (sleepMs <= 0) {
            return true;
        }
        try {
            Thread.sleep(sleepMs);
            return true;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
