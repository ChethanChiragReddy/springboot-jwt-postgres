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
import com.fasterxml.jackson.annotation.JsonAlias;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserRepository users;
    private final UserAuthenticationLookupService userLookup;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwtEncoder;
    private final JwtRevocationService revocationService;
    private final PasswordResetService passwordResetService;
    private final String issuer;
    private final long expiryMinutes;

    public AuthController(UserRepository users, UserAuthenticationLookupService userLookup,
            PasswordEncoder passwords, JwtEncoder jwtEncoder,
            JwtRevocationService revocationService,
            PasswordResetService passwordResetService,
            @Value("${app.jwt.issuer}") String issuer,
            @Value("${app.jwt.expiry-minutes}") long expiryMinutes) {
        this.users = users;
        this.userLookup = userLookup;
        this.passwords = passwords;
        this.jwtEncoder = jwtEncoder;
        this.revocationService = revocationService;
        this.passwordResetService = passwordResetService;
        this.issuer = issuer;
        this.expiryMinutes = expiryMinutes;
    }

    public record Credentials(@NotBlank @Email String email,
                              @NotBlank @Size(min = 8, max = 72) String password) {}
    public record Registered(Long id, String email, Role role) {}
    public record TokenResponse(String tokenType, String accessToken, long expiresInSeconds) {}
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
        Instant now = Instant.now();
        Instant expires = now.plus(expiryMinutes, ChronoUnit.MINUTES);
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .id(UUID.randomUUID().toString())
            .issuer(issuer).subject(user.email()).issuedAt(now).expiresAt(expires)
            .claim("roles", List.of("ROLE_" + user.role().name()))
            .build();
        String jwt = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new TokenResponse("Bearer", jwt, expiryMinutes * 60);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt jwt) {
        if (jwt != null) {
            revocationService.revokeToken(jwt.getId(), jwt.getExpiresAt());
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
