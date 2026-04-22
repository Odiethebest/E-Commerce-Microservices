package com.example.shoppingcart;

import com.example.shoppingcart.external.CartSnapshotStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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

    public KvCartSnapshotStore(
            @Value("${app.kv.enabled:${kv.enabled:false}}") boolean enabled,
            @Value("${app.kv.base-url:${kv.base-url:http://localhost:8080}}") String baseUrl,
            ObjectMapper objectMapper) {
        this.enabled = enabled;
        this.baseUrl = baseUrl;
        this.objectMapper = objectMapper;
        this.restTemplate = new RestTemplate();
    }

    @Override
    public void save(Cart cart) {
        if (!enabled) {
            return;
        }
        try {
            String snapshot = objectMapper.writeValueAsString(cart);
            Map<String, Object> request = new HashMap<>();
            request.put("key", cartKey(cart.getCartId()));
            request.put("value", snapshot);
            restTemplate.put(baseUrl + "/kv", request);
        } catch (Exception e) {
            log.warn("Failed to persist cart {} to KV store: {}", cart.getCartId(), e.getMessage());
        }
    }

    @Override
    public Optional<Cart> load(int cartId) {
        if (!enabled) {
            return Optional.empty();
        }
        try {
            String key = URLEncoder.encode(cartKey(cartId), StandardCharsets.UTF_8);
            ResponseEntity<Map> response = restTemplate.getForEntity(baseUrl + "/kv?key=" + key, Map.class);
            Map body = response.getBody();
            if (body == null || !(body.get("value") instanceof String)) {
                return Optional.empty();
            }
            Cart cart = objectMapper.readValue((String) body.get("value"), Cart.class);
            return Optional.of(cart);
        } catch (HttpClientErrorException.NotFound notFound) {
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Failed to load cart {} from KV store: {}", cartId, e.getMessage());
            return Optional.empty();
        }
    }

    private String cartKey(int cartId) {
        return "cart:" + cartId;
    }
}
