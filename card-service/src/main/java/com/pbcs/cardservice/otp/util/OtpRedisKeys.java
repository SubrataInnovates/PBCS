package com.pbcs.cardservice.otp.util;

import java.util.UUID;

public final class OtpRedisKeys {

    private static final String PREFIX =
            "pbcs:card-service:v1:otp:";

    private OtpRedisKeys() {
    }

    private static String base(UUID cardReference) {
        return PREFIX + "{" + cardReference + "}:";
    }

    public static String challenge(UUID cardReference) {
        return base(cardReference) + "challenge";
    }

    public static String cooldown(UUID cardReference) {
        return base(cardReference) + "cooldown";
    }

    public static String sendCount(UUID cardReference) {
        return base(cardReference) + "send-count";
    }

    public static String failedAttempts(UUID cardReference) {
        return base(cardReference) + "failed-attempts";
    }

    public static String lock(UUID cardReference) {
        return base(cardReference) + "lock";
    }
}