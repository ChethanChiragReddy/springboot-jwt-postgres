package com.example.jwtauth.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimitingFilterTest {
    @Test
    void rejectsRequestsOverTheLoginLimit() throws Exception {
        RateLimitProperties properties = new RateLimitProperties(true, 2, 60, 2, 60);
        RateLimitingFilter filter = new RateLimitingFilter(properties);
        FilterChain chain = (request, response) -> {};

        MockHttpServletResponse first = request(filter, "/api/auth/login", "192.0.2.1", chain);
        MockHttpServletResponse second = request(filter, "/api/auth/login", "192.0.2.1", chain);
        MockHttpServletResponse third = request(filter, "/api/auth/login", "192.0.2.1", chain);

        assertEquals(200, first.getStatus());
        assertEquals(200, second.getStatus());
        assertEquals(429, third.getStatus());
        assertEquals("0", second.getHeader("X-RateLimit-Remaining"));
        assertEquals("0", third.getHeader("X-RateLimit-Remaining"));
    }

    @Test
    void loginAndRegisterLimitsAreIndependent() throws Exception {
        RateLimitProperties properties = new RateLimitProperties(true, 1, 60, 1, 60);
        RateLimitingFilter filter = new RateLimitingFilter(properties);
        FilterChain chain = (request, response) -> {};

        MockHttpServletResponse login = request(filter, "/api/auth/login", "192.0.2.2", chain);
        MockHttpServletResponse register = request(filter, "/api/auth/register", "192.0.2.2", chain);

        assertEquals(200, login.getStatus());
        assertEquals(200, register.getStatus());
    }

    private MockHttpServletResponse request(RateLimitingFilter filter, String path, String remoteAddress,
                                            FilterChain chain) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr(remoteAddress);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }
}
