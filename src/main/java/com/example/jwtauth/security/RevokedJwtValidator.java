package com.example.jwtauth.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class RevokedJwtValidator implements OAuth2TokenValidator<Jwt> {
    private final JwtRevocationService revocationService;

    public RevokedJwtValidator(JwtRevocationService revocationService) {
        this.revocationService = revocationService;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        if (revocationService.isRevoked(token.getId())) {
            OAuth2Error error = new OAuth2Error(
                "token_revoked",
                "The access token has been revoked",
                null
            );
            return OAuth2TokenValidatorResult.failure(error);
        }
        return OAuth2TokenValidatorResult.success();
    }
}
