package com.example.jwtauth.security;

import java.security.SecureRandom;
import java.time.Instant;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

@Service
public class TotpService {
    private static final int PERIOD_SECONDS = 30;
    private static final int CODE_DIGITS = 6;
    private static final char[] BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();

    private final SecureRandom random = new SecureRandom();

    public String generateSecret() {
        byte[] bytes = new byte[20];
        random.nextBytes(bytes);
        return encodeBase32(bytes);
    }

    public boolean verify(String secret, String code) {
        if (secret == null || code == null || !code.matches("\\d{" + CODE_DIGITS + "}")) {
            return false;
        }
        long currentCounter = Instant.now().getEpochSecond() / PERIOD_SECONDS;
        for (long counter = currentCounter - 1; counter <= currentCounter + 1; counter++) {
            String expected;
            try {
                expected = generateCode(secret, counter);
            } catch (IllegalStateException e) {
                return false;
            }
            if (constantTimeEquals(expected, code)) {
                return true;
            }
        }
        return false;
    }

    public String buildOtpAuthUri(String issuer, String email, String secret) {
        String safeIssuer = issuer.replace(" ", "%20");
        String safeEmail = email.replace("@", "%40");
        return "otpauth://totp/" + safeIssuer + ":" + safeEmail
            + "?secret=" + secret + "&issuer=" + safeIssuer + "&algorithm=SHA1&digits=6&period=30";
    }

    String generateCode(String secret, long counter) {
        try {
            byte[] key = decodeBase32(secret);
            byte[] data = new byte[8];
            for (int i = 7; i >= 0; i--) {
                data[i] = (byte) counter;
                counter >>>= 8;
            }
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0xf;
            int binary = ((hash[offset] & 0x7f) << 24)
                | ((hash[offset + 1] & 0xff) << 16)
                | ((hash[offset + 2] & 0xff) << 8)
                | (hash[offset + 3] & 0xff);
            int modulus = (int) Math.pow(10, CODE_DIGITS);
            return String.format(java.util.Locale.ROOT, "%06d", binary % modulus);
        } catch (Exception e) {
            throw new IllegalStateException("Could not generate TOTP", e);
        }
    }

    private static boolean constantTimeEquals(String left, String right) {
        if (left.length() != right.length()) {
            return false;
        }
        int mismatch = 0;
        for (int i = 0; i < left.length(); i++) {
            mismatch |= left.charAt(i) ^ right.charAt(i);
        }
        return mismatch == 0;
    }

    private static String encodeBase32(byte[] data) {
        StringBuilder result = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsLeft = 0;
        for (byte value : data) {
            buffer = (buffer << 8) | (value & 0xff);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                result.append(BASE32_ALPHABET[(buffer >> (bitsLeft - 5)) & 0x1f]);
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            result.append(BASE32_ALPHABET[(buffer << (5 - bitsLeft)) & 0x1f]);
        }
        return result.toString();
    }

    private static byte[] decodeBase32(String secret) {
        String normalized = secret.trim().toUpperCase(java.util.Locale.ROOT).replace("=", "");
        byte[] result = new byte[normalized.length() * 5 / 8];
        int buffer = 0;
        int bitsLeft = 0;
        int index = 0;
        for (char character : normalized.toCharArray()) {
            int value = character >= 'A' && character <= 'Z'
                ? character - 'A'
                : character >= '2' && character <= '7'
                    ? character - '2' + 26
                    : -1;
            if (value < 0) {
                throw new IllegalArgumentException("Invalid Base32 secret");
            }
            buffer = (buffer << 5) | value;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                result[index++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xff);
                bitsLeft -= 8;
            }
        }
        return result;
    }
}
