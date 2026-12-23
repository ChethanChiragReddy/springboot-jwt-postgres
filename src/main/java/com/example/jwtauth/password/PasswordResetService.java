package com.example.jwtauth.password;

import com.example.jwtauth.user.AppUser;
import com.example.jwtauth.user.UserAuthenticationLookupService;
import com.example.jwtauth.user.UserRepository;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PasswordResetService {
    private static final String RESET_KEY_PREFIX = "password-reset:";
    private static final Duration RESET_TOKEN_TTL = Duration.ofMinutes(15);

    private final UserRepository users;
    private final UserAuthenticationLookupService userLookup;
    private final PasswordEncoder passwords;
    private final StringRedisTemplate redis;

    public PasswordResetService(UserRepository users,
                                UserAuthenticationLookupService userLookup,
                                PasswordEncoder passwords,
                                StringRedisTemplate redis) {
        this.users = users;
        this.userLookup = userLookup;
        this.passwords = passwords;
        this.redis = redis;
    }

    public String createResetToken(String email) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        AppUser user = users.findByEmail(normalizedEmail).orElse(null);
        if (user == null) {
            return null;
        }

        String token = UUID.randomUUID().toString();
        redis.opsForValue().set(RESET_KEY_PREFIX + token, normalizedEmail, RESET_TOKEN_TTL);
        return token;
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired reset token");
        }

        String key = RESET_KEY_PREFIX + token.trim();
        String email = redis.opsForValue().getAndDelete(key);
        if (email == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired reset token");
        }

        AppUser user = users.findByEmail(email)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Invalid or expired reset token"));
        user.setPasswordHash(passwords.encode(newPassword));
        users.save(user);
        userLookup.evictEmail(email);
        String familyKey = "refresh-tokens:" + email;
        java.util.Set<String> refreshTokens = redis.opsForSet().members(familyKey);
        if (refreshTokens != null) {
            for (String refreshToken : refreshTokens) {
                redis.delete("refresh-token:" + refreshToken);
            }
        }
        redis.delete(familyKey);
    }
}
