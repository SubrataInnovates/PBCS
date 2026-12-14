
package com.pbcs.cardservice.ratelimit.service;

import java.util.List;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import com.pbcs.cardservice.ratelimit.dto.RateLimitResult;
import com.pbcs.cardservice.ratelimit.util.RateLimitRedisKeys;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RedisRateLimitService {

    private final StringRedisTemplate redisTemplate;

    private static final int MAX_CAPACITY = 10000;

    private static final int MAX_REFILL_RATE = 10000;

    private static final DefaultRedisScript<List>
            TOKEN_BUCKET_SCRIPT = createScript();


    // ==========================================
    // LOAD LUA SCRIPT
    // ==========================================

    private static DefaultRedisScript<List> createScript() {

        DefaultRedisScript<List> script =
                new DefaultRedisScript<>();

        script.setLocation(
                new ClassPathResource(
                        "scripts/token-bucket.lua"
                )
        );

        script.setResultType(List.class);

        return script;
    }


    // ==========================================
    // CHECK RATE LIMIT
    // ==========================================

    public RateLimitResult tryConsume(
            String userId,
            String operation,
            int capacity,
            int refillPerMinute) {

        validateConfiguration(
                capacity,
                refillPerMinute
        );

        String key = RateLimitRedisKeys.bucket(
                userId,
                operation
        );


        // Execute the complete token bucket operation
        // atomically inside Redis

        List<?> result = redisTemplate.execute(
                TOKEN_BUCKET_SCRIPT,
                List.of(key),
                String.valueOf(capacity),
                String.valueOf(refillPerMinute)
        );


        // Validate Redis response

        if (result == null || result.size() != 3) {

            throw new IllegalStateException(
                    "Invalid Redis rate limit response"
            );
        }

        long allowed = readNumber(result.get(0));

        long remainingTokens = readNumber(result.get(1));

        long retryAfter = readNumber(result.get(2));


        if ((allowed != 0 && allowed != 1)
                || remainingTokens < 0
                || remainingTokens > capacity
                || retryAfter < 0
                || (allowed == 1 && retryAfter != 0)
                || (allowed == 0 && retryAfter < 1)) {

            throw new IllegalStateException(
                    "Unexpected Redis rate limit result"
            );
        }


        return new RateLimitResult(
                allowed == 1,
                remainingTokens,
                retryAfter
        );
    }


    // ==========================================
    // VALIDATE CONFIGURATION
    // ==========================================

    private void validateConfiguration(
            int capacity,
            int refillPerMinute) {

        if (capacity < 1
                || capacity > MAX_CAPACITY
                || refillPerMinute < 1
                || refillPerMinute > MAX_REFILL_RATE) {

            throw new IllegalArgumentException(
                    "Invalid rate limit configuration"
            );
        }
    }


    // ==========================================
    // READ REDIS NUMERIC RESPONSE
    // ==========================================

    private long readNumber(Object value) {

        if (value instanceof Number number) {

            return number.longValue();
        }

        throw new IllegalStateException(
                "Invalid Redis numeric response"
        );
    }
}
