package com.nexora.backend.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtUtil {

    @Value("${jwt.secret:}")
    private String SECRET;

    private static final long ADMIN_EXPIRATION_MS = 1000L * 60 * 60 * 8; // 8 hours
    private static final long USER_EXPIRATION_MS = 1000L * 60 * 60 * 24; // 24 hours
    private static final int MIN_SECRET_BYTES = 32;
    private static final String ROLE_CLAIM = "role";
    private static final String TOKEN_VERSION_CLAIM = "tv";

    private Key getSigningKey() {
        if (SECRET == null || SECRET.isBlank()) {
            throw new IllegalStateException("JWT secret is not configured.");
        }
        byte[] keyBytes = SECRET.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT secret must be at least 32 bytes.");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    public String generateToken(String username) {
        return generateToken(username, SecurityRoles.ADMIN);
    }

    public String generateToken(String username, String role) {
        return generateToken(username, role, 0);
    }

    public String generateToken(String username, String role, int tokenVersion) {
        if (!SecurityRoles.isValidRole(role)) {
            throw new IllegalArgumentException("Unsupported role: " + role);
        }
        long ttlMs = SecurityRoles.ADMIN.equals(role) ? ADMIN_EXPIRATION_MS : USER_EXPIRATION_MS;
        return Jwts.builder()
                .setId(UUID.randomUUID().toString())
                .setSubject(username)
                .claim(ROLE_CLAIM, role)
                .claim(TOKEN_VERSION_CLAIM, tokenVersion)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + ttlMs))
                .signWith(getSigningKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String extractUsername(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody()
                .getSubject();
    }

    public String extractRole(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody()
                .get(ROLE_CLAIM, String.class);
    }

    public int extractTokenVersion(String token) {
        Integer tv = Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody()
                .get(TOKEN_VERSION_CLAIM, Integer.class);
        return tv != null ? tv : 0;
    }

    public long extractExpirationMillis(String token) {
        Date exp = Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody()
                .getExpiration();
        return exp != null ? exp.getTime() : 0L;
    }

    public boolean isTokenValid(String token) {
        Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token);
        return true;
    }
}
