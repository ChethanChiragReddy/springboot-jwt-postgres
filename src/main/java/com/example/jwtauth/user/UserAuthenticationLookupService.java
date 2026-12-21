package com.example.jwtauth.user;

import java.io.Serializable;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;

@Service
public class UserAuthenticationLookupService {
    private final UserRepository users;

    public UserAuthenticationLookupService(UserRepository users) {
        this.users = users;
    }

    @Cacheable(cacheNames = "userCredentials", key = "#p0")
    public LoginCredentials findByEmail(String email) {
        AppUser user = users.findByEmail(email)
            .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));
        return new LoginCredentials(user.getEmail(), user.getPasswordHash());
    }

    public record LoginCredentials(String email, String passwordHash) implements Serializable {}
}
