package com.example.shoppingcart;

import com.example.shoppingcart.external.CartSnapshotStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Component
public class KvCartSnapshotStore implements CartSnapshotStore {

    private static final Logger log = LoggerFactory.getLogger(KvCartSnapshotStore.class);

    private final boolean enabled;
    private final String baseUrl;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final int retryMaxAttempts;
    private final long retryInitialBackoffMs;
    private final long retryMaxBackoffMs;

    @Autowired
    public KvCartSnapshotStore(
            @Value("${app.kv.enabled:${kv.enabled:false}}") boolean enabled,
            @Value("${app.kv.base-url:${kv.base-url:http://localhost:8080}}") String baseUrl,
            @Value("${app.kv.connect-timeout-ms:500}") int connectTimeoutMs,
            @Value("${app.kv.read-timeout-ms:1000}") int readTimeoutMs,
            @Value("${app.kv.retry.max-attempts:2}") int retryMaxAttempts,
            @Value("${app.kv.retry.initial-backoff-ms:50}") long retryInitialBackoffMs,
            @Value("${app.kv.retry.max-backoff-ms:250}") long retryMaxBackoffMs,
            ObjectMapper objectMapper) {
        this(
                enabled,
                baseUrl,
                createRestTemplate(connectTimeoutMs, readTimeoutMs),
                objectMapper,
                retryMaxAttempts,
                retryInitialBackoffMs,
                retryMaxBackoffMs
        );
    }

    KvCartSnapshotStore(
            boolean enabled,
            String baseUrl,
            RestTemplate restTemplate,
            ObjectMapper objectMapper,
            int retryMaxAttempts,
            long retryInitialBackoffMs,
            long retryMaxBackoffMs) {
        this.enabled = enabled;
        this.baseUrl = baseUrl;
        this.objectMapper = objectMapper;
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
    public void save(Cart cart) {
        if (!enabled) {
            return;
        }
        executeWithRetry(
                "save",
                cart.getCartId(),
                () -> {
                    String snapshot = objectMapper.writeValueAsString(cart);
                    Map<String, Object> request = new HashMap<>();
                    request.put("key", cartKey(cart.getCartId()));
                    request.put("value", snapshot);
                    restTemplate.put(baseUrl + "/kv", request);
                    return null;
                }
        );
    }

    @Override
    public Optional<Cart> load(int cartId) {
        if (!enabled) {
            return Optional.empty();
        }
        return executeWithRetry(
                "load",
                cartId,
                () -> {
                    ResponseEntity<Map> response = restTemplate.getForEntity(
                            baseUrl + "/kv?key={key}",
                            Map.class,
                            cartKey(cartId)
                    );
                    Map body = response.getBody();
                    if (body == null || !(body.get("value") instanceof String)) {
                        return Optional.empty();
                    }
                    Cart cart = objectMapper.readValue((String) body.get("value"), Cart.class);
                    return Optional.of(cart);
                }
        );
    }

    private String cartKey(int cartId) {
        return "cart:" + cartId;
    }

    private <T> T executeWithRetry(String operation, int cartId, RetryOperation<T> call) {
        int attempt = 1;
        while (true) {
            try {
                return call.execute();
            } catch (HttpClientErrorException.NotFound notFound) {
                return fallbackValue(operation);
            } catch (Exception ex) {
                boolean retryable = isRetryable(ex);
                if (!retryable || attempt >= retryMaxAttempts) {
                    log.warn("KV {} failed for cart {} after {} attempt(s): {}",
                            operation,
                            cartId,
                            attempt,
                            ex.getMessage());
                    return fallbackValue(operation);
                }
                sleepBeforeRetry(attempt);
                attempt++;
            }
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T fallbackValue(String operation) {
        if ("save".equals(operation)) {
            return null;
        }
        return (T) Optional.empty();
    }

    private boolean isRetryable(Exception ex) {
        if (ex instanceof ResourceAccessException) {
            return true;
        }
        if (ex instanceof HttpServerErrorException) {
            return true;
        }
        if (ex instanceof HttpClientErrorException httpError) {
            HttpStatusCode code = httpError.getStatusCode();
            return code.value() == 429;
        }
        return false;
    }

    private void sleepBeforeRetry(int attempt) {
        long candidate = retryInitialBackoffMs * (1L << Math.max(0, attempt - 1));
        long sleepMs = Math.min(candidate, retryMaxBackoffMs);
        if (sleepMs <= 0) {
            return;
        }
        try {
            Thread.sleep(sleepMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    @FunctionalInterface
    private interface RetryOperation<T> {
        T execute() throws Exception;
    }
}
