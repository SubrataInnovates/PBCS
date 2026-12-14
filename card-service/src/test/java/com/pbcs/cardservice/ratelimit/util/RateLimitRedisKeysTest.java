
package com.pbcs.cardservice.ratelimit.util;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RateLimitRedisKeysTest {

    private static final String PREFIX =
            "pbcs:card-service:v1:rate-limit:";


    @Test
    void shouldGenerateDeterministicKey() {

        String keyOne = RateLimitRedisKeys.bucket(
                "user-101",
                "reload"
        );

        String keyTwo = RateLimitRedisKeys.bucket(
                "user-101",
                "reload"
        );

        assertThat(keyOne).isEqualTo(keyTwo);
    }


    @Test
    void shouldGenerateDifferentKeysForDifferentUsers() {

        String keyOne = RateLimitRedisKeys.bucket(
                "user-101",
                "reload"
        );

        String keyTwo = RateLimitRedisKeys.bucket(
                "user-102",
                "reload"
        );

        assertThat(keyOne).isNotEqualTo(keyTwo);
    }


    @Test
    void shouldGenerateDifferentKeysForDifferentOperations() {

        String reloadKey = RateLimitRedisKeys.bucket(
                "user-101",
                "reload"
        );

        String debitKey = RateLimitRedisKeys.bucket(
                "user-101",
                "debit"
        );

        assertThat(reloadKey)
                .isNotEqualTo(debitKey);
    }


    @Test
    void shouldNotExposeRawUserId() {

        String key = RateLimitRedisKeys.bucket(
                "customer@example.com",
                "reload"
        );

        assertThat(key)
                .startsWith(PREFIX)
                .endsWith(":reload")
                .doesNotContain("customer@example.com");

        assertThat(key).matches(
                "pbcs:card-service:v1:rate-limit:"
                + "\\{[a-f0-9]{64}\\}:reload"
        );
    }


    @Test
    void shouldRejectInvalidUserIds() {

        assertThatThrownBy(() ->
                RateLimitRedisKeys.bucket(
                        null, "reload"
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                RateLimitRedisKeys.bucket(
                        "", "reload"
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                RateLimitRedisKeys.bucket(
                        "a".repeat(129), "reload"
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }


    @Test
    void shouldRejectInvalidOperationNames() {

        assertThatThrownBy(() ->
                RateLimitRedisKeys.bucket(
                        "user-101", null
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                RateLimitRedisKeys.bucket(
                        "user-101", ""
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                RateLimitRedisKeys.bucket(
                        "user-101",
                        "/api/v1/cards/123/reload"
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }


    @Test
    void shouldShareOtpRequestBucketAcrossCards() {

        RateLimitOperationResolver resolver =
                new RateLimitOperationResolver();

        var requestOne =
                new org.springframework.mock.web
                        .MockHttpServletRequest(
                            "POST",
                            "/api/v1/cards/111/activation/otp"
                        );

        var requestTwo =
                new org.springframework.mock.web
                        .MockHttpServletRequest(
                            "POST",
                            "/api/v1/cards/222/unblock/otp"
                        );

        String operationOne = resolver.resolve(requestOne)
                .orElseThrow()
                .getKey();

        String operationTwo = resolver.resolve(requestTwo)
                .orElseThrow()
                .getKey();

        String keyOne = RateLimitRedisKeys.bucket(
                "user-101",
                operationOne
        );

        String keyTwo = RateLimitRedisKeys.bucket(
                "user-101",
                operationTwo
        );

        assertThat(keyOne).isEqualTo(keyTwo);
    }
}
