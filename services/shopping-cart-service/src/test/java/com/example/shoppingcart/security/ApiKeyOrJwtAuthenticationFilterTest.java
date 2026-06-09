package com.example.shoppingcart.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiKeyOrJwtAuthenticationFilterTest {

    private static final String API_KEY = "test-api-key-value";
    private static final String JWT_SECRET = "test-jwt-secret-at-least-32-bytes-long!!";

    private AppAuthProperties props;
    private ApiKeyOrJwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        props = new AppAuthProperties();
        props.setEnabled(true);
        props.setApiKey(API_KEY);
        props.setJwtSecret(JWT_SECRET);
        filter = new ApiKeyOrJwtAuthenticationFilter(props);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void validApiKeyHeader_setsAuthentication() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/shopping-carts/abc");
        req.addHeader("X-API-Key", API_KEY);
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth, "expected authentication to be set on valid X-API-Key");
        assertEquals("api-key-client", auth.getPrincipal());
        assertTrue(auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_CLIENT")));
    }

    @Test
    void validJwtBearer_setsAuthentication() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .subject("alice")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key)
                .compact();

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/shopping-carts/abc");
        req.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth, "expected authentication to be set on valid JWT");
        assertEquals("alice", auth.getPrincipal());
    }

    @Test
    void noCredentials_leavesContextEmpty() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/shopping-carts/abc");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "expected no authentication when neither header is present");
    }

    @Test
    void wrongApiKey_leavesContextEmpty() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/shopping-carts/abc");
        req.addHeader("X-API-Key", "wrong-key");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "expected no authentication on wrong API key");
    }

    @Test
    void tamperedJwt_leavesContextEmpty() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor("a-different-secret-also-32-bytes-long!!!"
                .getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .subject("attacker")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key)
                .compact();

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/shopping-carts/abc");
        req.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "expected no authentication when JWT is signed with a different secret");
    }
}
