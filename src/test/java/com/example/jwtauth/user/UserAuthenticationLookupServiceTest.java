package com.example.jwtauth.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.BadCredentialsException;

class UserAuthenticationLookupServiceTest {
    private AnnotationConfigApplicationContext context;
    private UserRepository users;
    private UserAuthenticationLookupService lookup;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext(TestConfig.class);
        users = context.getBean(UserRepository.class);
        lookup = context.getBean(UserAuthenticationLookupService.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void cachesSuccessfulLookupByEmail() {
        String email = "user@example.com";
        when(users.findByEmail(email)).thenReturn(Optional.of(new AppUser(email, "bcrypt-hash", Role.ADMIN)));

        UserAuthenticationLookupService.LoginCredentials first = lookup.findByEmail(email);
        UserAuthenticationLookupService.LoginCredentials second = lookup.findByEmail(email);

        assertEquals(first, second);
        assertEquals(email, first.email());
        assertEquals("bcrypt-hash", first.passwordHash());
        assertEquals(Role.ADMIN, first.role());
        verify(users, times(1)).findByEmail(email);
    }

    @Test
    void usesSeparateCacheEntriesForDifferentEmails() {
        String firstEmail = "first@example.com";
        String secondEmail = "second@example.com";
        when(users.findByEmail(firstEmail)).thenReturn(Optional.of(new AppUser(firstEmail, "first-hash")));
        when(users.findByEmail(secondEmail)).thenReturn(Optional.of(new AppUser(secondEmail, "second-hash")));

        assertEquals(firstEmail, lookup.findByEmail(firstEmail).email());
        assertEquals(secondEmail, lookup.findByEmail(secondEmail).email());

        verify(users).findByEmail(firstEmail);
        verify(users).findByEmail(secondEmail);
    }

    @Test
    void doesNotCacheFailedLookup() {
        String email = "missing@example.com";
        when(users.findByEmail(email)).thenReturn(Optional.empty());

        assertThrows(BadCredentialsException.class, () -> lookup.findByEmail(email));
        assertThrows(BadCredentialsException.class, () -> lookup.findByEmail(email));

        verify(users, times(2)).findByEmail(email);
    }

    @Configuration
    @EnableCaching
    static class TestConfig {
        @Bean
        UserRepository userRepository() {
            return mock(UserRepository.class);
        }

        @Bean
        UserAuthenticationLookupService userAuthenticationLookupService(UserRepository users) {
            return new UserAuthenticationLookupService(users);
        }

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager("userCredentials");
        }
    }
}
