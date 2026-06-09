package edu.neu.cs6650.assignment4.kvnode.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class ApiKeyOrJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String API_KEY_HEADER = "X-API-Key";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final AppAuthProperties props;

    public ApiKeyOrJwtAuthenticationFilter(AppAuthProperties props) {
        this.props = props;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        AbstractAuthenticationToken authentication = tryApiKey(request);
        if (authentication == null) {
            authentication = tryBearerJwt(request);
        }
        if (authentication != null) {
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }
        chain.doFilter(request, response);
    }

    private AbstractAuthenticationToken tryApiKey(HttpServletRequest request) {
        String configured = props.getApiKey();
        if (configured == null || configured.isEmpty()) {
            return null;
        }
        String presented = request.getHeader(API_KEY_HEADER);
        if (presented != null && presented.equals(configured)) {
            return new UsernamePasswordAuthenticationToken(
                    "api-key-client", null,
                    List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
        }
        return null;
    }

    private AbstractAuthenticationToken tryBearerJwt(HttpServletRequest request) {
        String secret = props.getJwtSecret();
        if (secret == null || secret.isEmpty()) {
            return null;
        }
        String header = request.getHeader(AUTHORIZATION_HEADER);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return null;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        try {
            byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
            SecretKey key = Keys.hmacShaKeyFor(keyBytes);
            String subject = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload()
                    .getSubject();
            return new UsernamePasswordAuthenticationToken(
                    subject != null ? subject : "jwt-client", null,
                    List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
        } catch (Exception ex) {
            return null;
        }
    }
}
