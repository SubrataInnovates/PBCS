
package com.pbcs.cardservice.ratelimit.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class RateLimitRedisKeys {

    private static final String PREFIX =
            "pbcs:card-service:v1:rate-limit:";

    private RateLimitRedisKeys() {
    }

    public static String bucket(
            String userId,
            String operation) {

        if (userId == null
                || userId.isBlank()
                || userId.length() > 128) {

            throw new IllegalArgumentException(
                    "Invalid user ID"
            );
        }

        if (operation == null
                || !operation.matches(
                        "[a-z0-9-]{1,64}"
                )) {

            throw new IllegalArgumentException(
                    "Invalid rate limit operation"
            );
        }

        return PREFIX
                + "{"
                + hashUserId(userId)
                + "}:"
                + operation;
    }

    private static String hashUserId(String userId) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    userId.getBytes(
                            StandardCharsets.UTF_8
                    )
            );

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException ex) {

            throw new IllegalStateException(
                    "SHA-256 algorithm unavailable",
                    ex
            );
        }
    }
}
