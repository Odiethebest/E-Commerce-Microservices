package com.example.shoppingcart;

import com.example.shoppingcart.external.CartSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KvCartSnapshotStoreTest {

    @Test
    void saveRetriesOnServerErrors() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        KvCartSnapshotStore store = store(true, restTemplate, 3);

        server.expect(once(), requestTo("http://kv.test/kv"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(once(), requestTo("http://kv.test/kv"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(once(), requestTo("http://kv.test/kv"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withStatus(HttpStatus.OK));

        store.save(new CartSnapshot(1, 10, Map.of(5, 2), null, null));
        server.verify();
    }

    @Test
    void loadRetriesTransientFailureAndReturnsCart() throws Exception {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        KvCartSnapshotStore store = store(true, restTemplate, 2);

        String snapshot = new ObjectMapper().writeValueAsString(new Cart(2, 99));
        String payload = "{\"value\":\"" + snapshot.replace("\"", "\\\"") + "\"}";

        server.expect(once(), requestTo("http://kv.test/kv?key=cart:2"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(once(), requestTo("http://kv.test/kv?key=cart:2"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(payload, MediaType.APPLICATION_JSON));

        Optional<CartSnapshot> cart = store.load(2);

        assertTrue(cart.isPresent());
        assertEquals(2, cart.get().cartId());
        assertEquals(99, cart.get().customerId());
        assertNull(cart.get().orderId());
        server.verify();
    }

    @Test
    void loadReturnsEmptyOnNotFoundWithoutRetry() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        KvCartSnapshotStore store = store(true, restTemplate, 3);

        server.expect(times(1), requestTo("http://kv.test/kv?key=cart:3"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        Optional<CartSnapshot> cart = store.load(3);

        assertTrue(cart.isEmpty());
        server.verify();
    }

    @Test
    void disabledStoreSkipsRemoteCalls() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        KvCartSnapshotStore store = store(false, restTemplate, 3);

        store.save(new CartSnapshot(10, 10, Map.of(), null, null));
        Optional<CartSnapshot> loaded = store.load(10);

        assertTrue(loaded.isEmpty());
        server.verify();
    }

    @Test
    void savesTheCheckoutStateAndReadsItBack() {
        InMemoryKvClient kv = new InMemoryKvClient();
        KvCartSnapshotStore store = new KvCartSnapshotStore(kv, new ObjectMapper());

        store.save(new CartSnapshot(4, 40, Map.of(5, 2), 17, null));

        assertEquals(Optional.of(new CartSnapshot(4, 40, Map.of(5, 2), 17, null)), store.load(4));
    }

    @Test
    void anOpenCartIsSavedWithoutAnOrderIdSoEarlierReleasesCanStillReadIt() throws Exception {
        InMemoryKvClient kv = new InMemoryKvClient();
        new KvCartSnapshotStore(kv, new ObjectMapper()).save(new CartSnapshot(4, 40, Map.of(5, 2), null, null));

        // Earlier releases read snapshots as a Cart, with a mapper that rejects unknown fields.
        Cart cart = new ObjectMapper().readValue(kv.data.get("cart:4"), Cart.class);

        assertEquals(Map.of(5, 2), cart.getItems());
    }

    @Test
    void savesThePendingPaymentKeyAndReadsItBack() {
        InMemoryKvClient kv = new InMemoryKvClient();
        KvCartSnapshotStore store = new KvCartSnapshotStore(kv, new ObjectMapper());

        store.save(new CartSnapshot(4, 40, Map.of(5, 2), null, "key-1"));

        assertEquals(Optional.of(new CartSnapshot(4, 40, Map.of(5, 2), null, "key-1")), store.load(4));
    }

    @Test
    void theReleaseBeforeThePaymentKeyStillReadsACartWithOne() throws Exception {
        InMemoryKvClient kv = new InMemoryKvClient();
        new KvCartSnapshotStore(kv, new ObjectMapper()).save(new CartSnapshot(4, 40, Map.of(5, 2), null, "key-1"));

        // That release read snapshots into this record with Spring Boot's ObjectMapper.
        PreviousCartSnapshot previous = Jackson2ObjectMapperBuilder.json().build()
                .readValue(kv.data.get("cart:4"), PreviousCartSnapshot.class);

        assertEquals(new PreviousCartSnapshot(4, 40, Map.of(5, 2), null), previous);
    }

    @Test
    void aSnapshotFromALaterReleaseStillLoads() {
        InMemoryKvClient kv = new InMemoryKvClient();
        kv.data.put("cart:4", "{\"cartId\":4,\"customerId\":40,\"items\":{\"5\":2},\"addedLater\":true}");

        Optional<CartSnapshot> loaded = new KvCartSnapshotStore(kv, new ObjectMapper()).load(4);

        assertEquals(Optional.of(new CartSnapshot(4, 40, Map.of(5, 2), null, null)), loaded);
    }

    private record PreviousCartSnapshot(int cartId, int customerId, Map<Integer, Integer> items, Integer orderId) {
    }

    @Test
    void anUnreachableKvNeverFailsTheCaller() {
        InMemoryKvClient kv = new InMemoryKvClient();
        kv.unreachable = true;
        KvCartSnapshotStore store = new KvCartSnapshotStore(kv, new ObjectMapper());

        store.save(new CartSnapshot(4, 40, Map.of(), null, null));

        assertFalse(store.load(4).isPresent());
    }

    private static KvCartSnapshotStore store(boolean enabled, RestTemplate restTemplate, int maxAttempts) {
        return new KvCartSnapshotStore(
                new HttpKvClient(enabled, "http://kv.test", restTemplate, maxAttempts, 0, 0),
                new ObjectMapper());
    }
}
