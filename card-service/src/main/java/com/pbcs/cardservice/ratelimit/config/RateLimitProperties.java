
package com.pbcs.cardservice.ratelimit.config;

import java.util.EnumMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import com.pbcs.cardservice.ratelimit.enums.RateLimitOperation;
import com.pbcs.cardservice.ratelimit.enums.RateLimitFailurePolicy;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import lombok.Getter;
import lombok.Setter;

@Component
@ConfigurationProperties(prefix = "pbcs.rate-limit")
@Validated
@Getter
@Setter
public class RateLimitProperties {

    private boolean enabled = true;

    @Valid
    @NotNull
    private Map<
            RateLimitOperation,
            @NotNull Policy
            > policies =
            new EnumMap<>(RateLimitOperation.class);


    public Policy getPolicy(
            RateLimitOperation operation) {

        Policy policy = policies.get(operation);

        if (policy == null) {

            throw new IllegalStateException(
                    "Missing rate limit policy: "
                    + operation
            );
        }

        return policy;
    }


    // Validate that every operation has a policy

    @AssertTrue(
        message = "All rate limit operations must have a policy"
    )
    public boolean isPolicyConfigurationComplete() {

        if (!enabled) {
            return true;
        }

        if (policies == null) {
            return false;
        }

        for (RateLimitOperation operation :
                RateLimitOperation.values()) {

            if (policies.get(operation) == null) {

                return false;
            }
        }

        return true;
    }


    // ==========================================
    // INDIVIDUAL RATE LIMIT POLICY
    // ==========================================

    @Getter
    @Setter
    public static class Policy {

        @Min(1)
        @Max(10000)
        private int capacity;

        @Min(1)
        @Max(10000)
        private int refillPerMinute;

        @NotNull
        private RateLimitFailurePolicy failurePolicy;
    }
}
