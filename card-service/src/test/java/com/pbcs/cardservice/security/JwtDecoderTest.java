
package com.pbcs.cardservice.security;

import static org.assertj.core.api.Assertions.*;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import com.sun.net.httpserver.HttpServer;

class JwtDecoderTest {

    private static final String ISSUER =
            "http://localhost:8081";

    private static final String AUDIENCE =
            "card-service";

    private static final String SUBJECT =
            "user-101";

    private static RSAKey trustedKey;

    private static RSAKey untrustedKey;

    private static JwtDecoder jwtDecoder;

    private static HttpServer jwksServer;


    // ==========================================
    // TEST SETUP
    // ==========================================

    @BeforeAll
    static void setUp() throws Exception {

        trustedKey = new RSAKeyGenerator(2048)
                .keyID("test-key-01")
                .generate();

        untrustedKey = new RSAKeyGenerator(2048)
                .keyID("test-key-01")
                .generate();

        String jwks = new JWKSet(
                trustedKey.toPublicJWK()
        ).toString();

        byte[] response =
                jwks.getBytes(StandardCharsets.UTF_8);

        // Start a temporary local HTTP server

        jwksServer = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        jwksServer.createContext(
                "/.well-known/jwks.json", exchange -> {

            try {

                exchange.getResponseHeaders().set(
                        "Content-Type",
                        "application/json"
                );

                exchange.sendResponseHeaders(
                        200, response.length
                );

                exchange.getResponseBody().write(response);

            } finally {

                exchange.close();
            }
        });

        jwksServer.start();

        String jwkSetUri =
                "http://127.0.0.1:"
                + jwksServer.getAddress().getPort()
                + "/.well-known/jwks.json";

        jwtDecoder = new JwtDecoderConfig()
                .jwtDecoder(
                        ISSUER,
                        jwkSetUri,
                        AUDIENCE
                );
    }


    // ==========================================
    // TEST 1: VALID JWT
    // ==========================================

    @Test
    void shouldAcceptValidJwt() throws Exception {

        String token = generateToken(
                trustedKey,
                ISSUER,
                AUDIENCE,
                SUBJECT,
                Instant.now().plusSeconds(900)
        );

        Jwt jwt = jwtDecoder.decode(token);

        assertThat(jwt.getSubject())
                .isEqualTo(SUBJECT);

        assertThat(jwt.getAudience())
                .contains(AUDIENCE);

        assertThat(jwt.getExpiresAt())
                .isAfter(Instant.now());

        assertThat(jwt.getClaimAsString("scope"))
                .isEqualTo("cards.read cards.create");
    }


    // ==========================================
    // TEST 2: INVALID SIGNATURE
    // ==========================================

    @Test
    void shouldRejectInvalidSignature() throws Exception {

        String token = generateToken(
                untrustedKey,
                ISSUER,
                AUDIENCE,
                SUBJECT,
                Instant.now().plusSeconds(900)
        );

        assertThatThrownBy(() ->
                jwtDecoder.decode(token)
        ).isInstanceOf(JwtException.class);
    }


    // ==========================================
    // TEST 3: INVALID ISSUER
    // ==========================================

    @Test
    void shouldRejectInvalidIssuer() throws Exception {

        String token = generateToken(
                trustedKey,
                "http://invalid-issuer",
                AUDIENCE,
                SUBJECT,
                Instant.now().plusSeconds(900)
        );

        assertThatThrownBy(() ->
                jwtDecoder.decode(token)
        ).isInstanceOf(JwtValidationException.class);
    }


    // ==========================================
    // TEST 4: INVALID AUDIENCE
    // ==========================================

    @Test
    void shouldRejectInvalidAudience() throws Exception {

        String token = generateToken(
                trustedKey,
                ISSUER,
                "user-service",
                SUBJECT,
                Instant.now().plusSeconds(900)
        );

        assertThatThrownBy(() ->
                jwtDecoder.decode(token)
        ).isInstanceOf(JwtValidationException.class);
    }


    // ==========================================
    // TEST 5: EXPIRED TOKEN
    // ==========================================

    @Test
    void shouldRejectExpiredToken() throws Exception {

        String token = generateToken(
                trustedKey,
                ISSUER,
                AUDIENCE,
                SUBJECT,
                Instant.now().minusSeconds(300)
        );

        assertThatThrownBy(() ->
                jwtDecoder.decode(token)
        ).isInstanceOf(JwtValidationException.class);
    }


    // ==========================================
    // TEST 6: MISSING EXPIRATION
    // ==========================================

    @Test
    void shouldRejectMissingExpiration() throws Exception {

        String token = generateToken(
                trustedKey,
                ISSUER,
                AUDIENCE,
                SUBJECT,
                null
        );

        assertThatThrownBy(() ->
                jwtDecoder.decode(token)
        ).isInstanceOf(JwtValidationException.class);
    }


    // ==========================================
    // TEST 7: MISSING SUBJECT
    // ==========================================

    @Test
    void shouldRejectMissingSubject() throws Exception {

        String token = generateToken(
                trustedKey,
                ISSUER,
                AUDIENCE,
                null,
                Instant.now().plusSeconds(900)
        );

        assertThatThrownBy(() ->
                jwtDecoder.decode(token)
        ).isInstanceOf(JwtValidationException.class);
    }


    // ==========================================
    // HELPER: GENERATE SIGNED JWT
    // ==========================================

    private static String generateToken(
            RSAKey signingKey,
            String issuer,
            String audience,
            String subject,
            Instant expiration) throws Exception {

        JWTClaimsSet.Builder claims =
                new JWTClaimsSet.Builder()
                        .issuer(issuer)
                        .audience(audience)
                        .issueTime(Date.from(
                                Instant.now().minusSeconds(3600)
                        ))
                        .claim(
                                "scope",
                                "cards.read cards.create"
                        );

        if (subject != null) {

            claims.subject(subject);
        }

        if (expiration != null) {

            claims.expirationTime(
                    Date.from(expiration)
            );
        }

        JWSHeader header =
                new JWSHeader.Builder(JWSAlgorithm.RS256)
                        .type(JOSEObjectType.JWT)
                        .keyID(signingKey.getKeyID())
                        .build();

        SignedJWT signedJWT = new SignedJWT(
                header,
                claims.build()
        );

        signedJWT.sign(
                new RSASSASigner(signingKey)
        );

        return signedJWT.serialize();
    }


    // ==========================================
    // CLEANUP
    // ==========================================

    @AfterAll
    static void tearDown() {

        if (jwksServer != null) {

            jwksServer.stop(0);
        }
    }
}

