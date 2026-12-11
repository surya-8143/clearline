package dev.clearline.common;

import java.nio.charset.StandardCharsets;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
class OperatorTokens {
    private final JwtDecoder decoder;

    OperatorTokens(@Value("${ADMIN_JWT_KEY:}") String key, @Value("${ADMIN_ISSUER:}") String issuer,
                   @Value("${ADMIN_JWKS_URI:}") String jwks) {
        if (!issuer.isBlank() && jwks.isBlank()) throw new IllegalArgumentException("Configure the issuer's JWKS URL");
        if (issuer.isBlank() && key.isBlank()) { decoder = null; return; }
        if (issuer.isBlank() && key.length() < 32) throw new IllegalArgumentException("Admin key too short");
        NimbusJwtDecoder jwt = issuer.isBlank()
                ? NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8),"HmacSHA256")).build()
                : NimbusJwtDecoder.withJwkSetUri(jwks).build();
        OAuth2TokenValidator<Jwt> claims = token -> token.getAudience().contains("clearline-admin")
                && token.getExpiresAt()!=null && token.getSubject()!=null && !token.getSubject().isBlank()
                ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        jwt.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(
                issuer.isBlank() ? "clearline-local" : issuer),claims));
        decoder = jwt;
    }

    Jwt authenticate(String header) {
        if (decoder==null || header==null || !header.startsWith("Bearer ")) return null;
        try { return decoder.decode(header.substring(7)); } catch(JwtException | IllegalArgumentException ignored) { return null; }
    }
}
