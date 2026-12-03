package com.jnapanam.sportszone.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Base64;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class JwtDecoderIssuerValidationTest {
    private static final String EXPECTED_ISSUER = "https://auth.playnexa.com";
    private JwtEncoder encoder;
    private org.springframework.security.oauth2.jwt.JwtDecoder decoder;

    @BeforeEach
    void setUp() {
        String encodedSecret = Base64.getEncoder().encodeToString(new byte[32]);
        SecretKey key = TokenService.secretKey(encodedSecret);
        encoder = NimbusJwtEncoder.withSecretKey(key).build();
        decoder = new SecurityConfig().jwtDecoder(key, EXPECTED_ISSUER);
    }

    @Test
    void acceptsTokensFromTheConfiguredIssuer() {
        var decoded = decoder.decode(token(EXPECTED_ISSUER));

        assertThat(decoded.getIssuer()).hasToString(EXPECTED_ISSUER);
    }

    @Test
    void rejectsOtherwiseValidTokensFromAnotherIssuer() {
        assertThatThrownBy(() -> decoder.decode(token("https://attacker.example")))
                .isInstanceOf(JwtException.class);
    }

    private String token(String issuer) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("playnexa-user")
                .issuedAt(now.minusSeconds(5))
                .expiresAt(now.plusSeconds(60))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
