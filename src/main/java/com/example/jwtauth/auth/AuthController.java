package com.example.jwtauth.auth;

import com.example.jwtauth.user.UserAuthenticationLookupService;
import com.example.jwtauth.user.AppUser;
import com.example.jwtauth.user.Role;
import com.example.jwtauth.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.example.jwtauth.security.JwtRevocationService;
import com.example.jwtauth.password.PasswordResetService;
import com.example.jwtauth.security.TotpService;
import com.fasterxml.jackson.annotation.JsonAlias;
import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserRepository users;
    private final UserAuthenticationLookupService userLookup;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwtEncoder;
    private final JwtRevocationService revocationService;
    private final PasswordResetService passwordResetService;
    private final TotpService totpService;
    private final StringRedisTemplate redis;
    private final String issuer;
    private final long expiryMinutes;
    @Value("${app.jwt.refresh-expiry-days:7}")
    private long refreshExpiryDays = 7;

    public AuthController(UserRepository users, UserAuthenticationLookupService userLookup,
            PasswordEncoder passwords, JwtEncoder jwtEncoder,
            JwtRevocationService revocationService,
            PasswordResetService passwordResetService,
            TotpService totpService,
            StringRedisTemplate redis,
            @Value("${app.jwt.issuer}") String issuer,
            @Value("${app.jwt.expiry-minutes}") long expiryMinutes) {
        this.users = users;
        this.userLookup = userLookup;
        this.passwords = passwords;
        this.jwtEncoder = jwtEncoder;
        this.revocationService = revocationService;
        this.passwordResetService = passwordResetService;
        this.totpService = totpService;
        this.redis = redis;
        this.issuer = issuer;
        this.expiryMinutes = expiryMinutes;
    }

    public record Credentials(@NotBlank @Email String email,
                              @NotBlank @Size(min = 8, max = 72) String password) {}
    public record Registered(Long id, String email, Role role) {}
    public record TokenResponse(String tokenType, String accessToken, long expiresInSeconds,
                                String refreshToken, long refreshExpiresInSeconds,
                                boolean mfaRequired, String mfaChallengeToken) {
        public TokenResponse(String tokenType, String accessToken, long expiresInSeconds) {
            this(tokenType, accessToken, expiresInSeconds, null, 0, false, null);
        }
        public TokenResponse(String tokenType, String accessToken, long expiresInSeconds,
                             boolean mfaRequired, String mfaChallengeToken) {
            this(tokenType, accessToken, expiresInSeconds, null, 0, mfaRequired, mfaChallengeToken);
        }
    }
    public record MfaCodeRequest(@NotBlank @Size(min = 6, max = 6) String code) {}
    public record MfaSetupResponse(String secret, String otpauthUri) {}
    public record MfaStatusResponse(boolean enabled) {}
    public record MfaVerifyRequest(
            @NotBlank String challengeToken,
            @NotBlank @Size(min = 6, max = 6) String code) {}
    public record RefreshRequest(
            @NotBlank @JsonAlias({"refresh_token", "refreshToken"}) String refreshToken) {}
    public record ForgotPasswordRequest(@NotBlank @Email String email) {}
    public record ForgotPasswordResponse(String message, String resetToken) {}
    public record ResetPasswordRequest(
            @JsonAlias("resetToken") @NotBlank String token,
            @JsonAlias("password") @NotBlank @Size(min = 8, max = 72) String newPassword) {}
    public record ResetPasswordResponse(String message) {}

    @PostMapping("/register")
    public ResponseEntity<Registered> register(@Valid @RequestBody Credentials request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(email)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
        try {
            AppUser saved = users.saveAndFlush(new AppUser(email, passwords.encode(request.password())));
            return ResponseEntity.status(HttpStatus.CREATED).body(
                new Registered(saved.getId(), saved.getEmail(), saved.getRole()));
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
        }
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody Credentials request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        UserAuthenticationLookupService.LoginCredentials user = userLookup.findByEmail(email);
        if (!passwords.matches(request.password(), user.passwordHash())) {
            throw new BadCredentialsException("Invalid credentials");
        }
        if (user.mfaEnabled()) {
            String challengeToken = UUID.randomUUID().toString();
            redis.opsForValue().set(
                "mfa-challenge:" + challengeToken,
                user.email(),
                Duration.ofMinutes(5));
            return new TokenResponse(null, null, 0, true, challengeToken);
        }
        return issueToken(user.email(), user.role());
    }

    private TokenResponse issueToken(String email, Role role) {
        Instant now = Instant.now();
        Instant expires = now.plus(expiryMinutes, ChronoUnit.MINUTES);
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .id(UUID.randomUUID().toString())
            .issuer(issuer).subject(email).issuedAt(now).expiresAt(expires)
            .claim("roles", List.of("ROLE_" + role.name()))
            .build();
        String jwt = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        String refreshToken = issueRefreshToken(email);
        return new TokenResponse("Bearer", jwt, expiryMinutes * 60,
            refreshToken, refreshExpiryDays * 24 * 60 * 60, false, null);
    }

    private String issueRefreshToken(String email) {
        String token = UUID.randomUUID().toString();
        Duration ttl = Duration.ofDays(refreshExpiryDays);
        redis.opsForValue().set("refresh-token:" + token, email, ttl);
        redis.opsForSet().add("refresh-tokens:" + email, token);
        redis.expire("refresh-tokens:" + email, ttl);
        return token;
    }

    private void revokeRefreshTokens(String email) {
        if (email == null) {
            return;
        }
        String familyKey = "refresh-tokens:" + email;
        java.util.Set<String> tokens = redis.opsForSet().members(familyKey);
        if (tokens != null) {
            for (String token : tokens) {
                redis.delete("refresh-token:" + token);
            }
        }
        redis.delete(familyKey);
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        String refreshToken = request.refreshToken().trim();
        String key = "refresh-token:" + refreshToken;
        String email = redis.opsForValue().getAndDelete(key);
        if (email == null) {
            throw new BadCredentialsException("Invalid or expired refresh token");
        }

        redis.opsForSet().remove("refresh-tokens:" + email, refreshToken);
        AppUser user = users.findByEmail(email)
            .orElseThrow(() -> new BadCredentialsException("Invalid or expired refresh token"));
        return issueToken(user.getEmail(), user.getRole());
    }

    @PostMapping("/mfa/setup")
    @Transactional
    public MfaSetupResponse setupMfa(@AuthenticationPrincipal Jwt jwt) {
        if (jwt == null) throw new BadCredentialsException("Authentication required");
        AppUser user = users.findByEmail(jwt.getSubject())
            .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));
        String secret = totpService.generateSecret();
        user.setMfaSecret(secret);
        users.save(user);
        userLookup.evictEmail(user.getEmail());
        return new MfaSetupResponse(secret, totpService.buildOtpAuthUri(issuer, user.getEmail(), secret));
    }

    @PostMapping("/mfa/enable")
    @Transactional
    public MfaStatusResponse enableMfa(@AuthenticationPrincipal Jwt jwt,
                                       @Valid @RequestBody MfaCodeRequest request) {
        if (jwt == null) throw new BadCredentialsException("Authentication required");
        AppUser user = users.findByEmail(jwt.getSubject())
            .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));
        if (user.getMfaSecret() == null || !totpService.verify(user.getMfaSecret(), request.code())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid MFA code");
        }
        user.setMfaEnabled(true);
        users.save(user);
        userLookup.evictEmail(user.getEmail());
        return new MfaStatusResponse(true);
    }

    @PostMapping("/mfa/disable")
    @Transactional
    public MfaStatusResponse disableMfa(@AuthenticationPrincipal Jwt jwt,
                                        @Valid @RequestBody MfaCodeRequest request) {
        if (jwt == null) throw new BadCredentialsException("Authentication required");
        AppUser user = users.findByEmail(jwt.getSubject())
            .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));
        if (!user.isMfaEnabled() || user.getMfaSecret() == null
                || !totpService.verify(user.getMfaSecret(), request.code())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid MFA code");
        }
        user.setMfaEnabled(false);
        user.setMfaSecret(null);
        users.save(user);
        userLookup.evictEmail(user.getEmail());
        return new MfaStatusResponse(false);
    }

    @PostMapping({"/mfa/verify", "/mfa/challenge"})
    public TokenResponse verifyMfa(@Valid @RequestBody MfaVerifyRequest request) {
        String key = "mfa-challenge:" + request.challengeToken().trim();
        String email = redis.opsForValue().get(key);
        if (email == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired MFA challenge");
        }
        AppUser user = users.findByEmail(email)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Invalid or expired MFA challenge"));
        if (!user.isMfaEnabled() || user.getMfaSecret() == null
                || !totpService.verify(user.getMfaSecret(), request.code())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid MFA code");
        }
        redis.delete(key);
        return issueToken(user.getEmail(), user.getRole());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt jwt,
                                       @RequestBody(required = false) RefreshRequest request) {
        if (jwt != null) {
            revocationService.revokeToken(jwt.getId(), jwt.getExpiresAt());
            revokeRefreshTokens(jwt.getSubject());
        } else if (request != null && request.refreshToken() != null
                && !request.refreshToken().isBlank()) {
            String refreshToken = request.refreshToken().trim();
            String email = redis.opsForValue().getAndDelete("refresh-token:" + refreshToken);
            if (email != null) {
                redis.opsForSet().remove("refresh-tokens:" + email, refreshToken);
                revokeRefreshTokens(email);
            }
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping({"/forgot-password", "/forgot"})
    public ResponseEntity<ForgotPasswordResponse> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request) {
        String token = passwordResetService.createResetToken(request.email());
        return ResponseEntity.ok(new ForgotPasswordResponse(
            "If the email is registered, a password reset token has been issued.",
            token));
    }

    @PostMapping({"/reset-password", "/reset"})
    public ResponseEntity<ResetPasswordResponse> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request) {
        passwordResetService.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.ok(new ResetPasswordResponse("Password has been reset."));
    }
}
