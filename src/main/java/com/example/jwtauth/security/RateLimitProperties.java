package com.example.jwtauth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        int loginLimit,
        int loginWindowSeconds,
        int registerLimit,
        int registerWindowSeconds) {

    public RateLimitProperties {
        if (loginLimit < 1) throw new IllegalArgumentException("app.rate-limit.login-limit must be at least 1");
        if (loginWindowSeconds < 1) throw new IllegalArgumentException("app.rate-limit.login-window-seconds must be at least 1");
        if (registerLimit < 1) throw new IllegalArgumentException("app.rate-limit.register-limit must be at least 1");
        if (registerWindowSeconds < 1) throw new IllegalArgumentException("app.rate-limit.register-window-seconds must be at least 1");
    }
}
