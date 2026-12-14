package com.pbcs.cardservice.ratelimit.dto;

public record RateLimitResult(

        boolean allowed,

        long remainingTokens,

        long retryAfterSeconds

) {
}