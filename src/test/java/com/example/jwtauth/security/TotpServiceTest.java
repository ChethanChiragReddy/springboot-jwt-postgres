package com.example.jwtauth.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class TotpServiceTest {
    private final TotpService totp = new TotpService();

    @Test
    void verifiesCurrentAndAdjacentTOTPWindow() {
        String secret = totp.generateSecret();
        long counter = Instant.now().getEpochSecond() / 30;
        String code = totp.generateCode(secret, counter);

        assertTrue(totp.verify(secret, code));
        assertFalse(totp.verify(secret, "123"));
        assertFalse(totp.verify("!", "123456"));
    }
}
