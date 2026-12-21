package com.example.jwtauth.security;

import java.time.Duration;
import java.time.Instant;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class JwtRevocationService {
    private static final String KEY_PREFIX = "revoked-jwt:";

    private final StringRedisTemplate redis;

    public JwtRevocationService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void revokeToken(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank() || expiresAt == null) {
            return;
        }
        Duration remaining = Duration.between(Instant.now(), expiresAt);
        if (remaining.isNegative() || remaining.isZero()) {
            return;
        }
        redis.opsForValue().set(KEY_PREFIX + jti, "revoked", remaining);
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        return Boolean.TRUE.equals(redis.hasKey(KEY_PREFIX + jti));
    }
}
