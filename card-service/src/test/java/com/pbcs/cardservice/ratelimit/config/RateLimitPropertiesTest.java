
package com.pbcs.cardservice.ratelimit.config;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import com.pbcs.cardservice.ratelimit.enums.RateLimitOperation;
import com.pbcs.cardservice.ratelimit.enums.RateLimitFailurePolicy;

class RateLimitPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            TestConfig.class
                    );


    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(
            RateLimitProperties.class
    )
    static class TestConfig {
    }


    // Generate valid configuration for all operations

    private ApplicationContextRunner validContext() {

        ApplicationContextRunner runner =
                contextRunner.withPropertyValues(
                        "pbcs.rate-limit.enabled=true"
                );

        for (RateLimitOperation operation :
                RateLimitOperation.values()) {

            String prefix =
                    "pbcs.rate-limit.policies."
                    + operation.getKey()
                    + ".";

            runner = runner.withPropertyValues(

                    prefix + "capacity=10",

                    prefix + "refill-per-minute=10",

                    prefix + "failure-policy=FAIL_CLOSED"
            );
        }

        return runner;
    }


    // TEST 1: Valid configuration

    @Test
    void shouldBindValidConfiguration() {

        validContext().run(context -> {

            assertThat(context).hasNotFailed();

            RateLimitProperties properties =
                    context.getBean(
                            RateLimitProperties.class
                    );

            assertThat(properties.isEnabled())
                    .isTrue();

            assertThat(properties.getPolicies())
                    .hasSize(
                            RateLimitOperation.values().length
                    );

            var policy = properties.getPolicy(
                    RateLimitOperation.RELOAD
            );

            assertThat(policy.getCapacity())
                    .isEqualTo(10);

            assertThat(policy.getRefillPerMinute())
                    .isEqualTo(10);

            assertThat(policy.getFailurePolicy())
                    .isEqualTo(
                            RateLimitFailurePolicy.FAIL_CLOSED
                    );
        });
    }


    // TEST 2: Missing operation policy

    @Test
    void shouldRejectMissingPolicies() {

        contextRunner
                .withPropertyValues(
                        "pbcs.rate-limit.enabled=true"
                )
                .run(context -> {

                    assertThat(context).hasFailed();

                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining(
                                "All rate limit operations must have a policy"
                            );
                });
    }


    // TEST 3: Invalid capacity

    @Test
    void shouldRejectZeroCapacity() {

        validContext()
                .withPropertyValues(
                    "pbcs.rate-limit.policies.reload.capacity=0"
                )
                .run(context -> {

                    assertThat(context).hasFailed();

                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("capacity");
                });
    }


    // TEST 4: Invalid refill rate

    @Test
    void shouldRejectInvalidRefillRate() {

        validContext()
                .withPropertyValues(
                    "pbcs.rate-limit.policies.reload.refill-per-minute=-5"
                )
                .run(context -> {

                    assertThat(context).hasFailed();

                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("refill");
                });
    }


    // TEST 5: Invalid failure policy

    @Test
    void shouldRejectInvalidFailurePolicy() {

        validContext()
                .withPropertyValues(
                    "pbcs.rate-limit.policies.reload.failure-policy=UNKNOWN"
                )
                .run(context -> {

                    assertThat(context).hasFailed();
                });
    }


    // TEST 6: Excessive capacity

    @Test
    void shouldRejectExcessiveCapacity() {

        validContext()
                .withPropertyValues(
                    "pbcs.rate-limit.policies.reload.capacity=10001"
                )
                .run(context -> {

                    assertThat(context).hasFailed();
                });
    }


    // TEST 7: Disabled rate limiting

    @Test
    void shouldAllowDisabledConfigurationWithoutPolicies() {

        contextRunner
                .withPropertyValues(
                        "pbcs.rate-limit.enabled=false"
                )
                .run(context -> {

                    assertThat(context).hasNotFailed();

                    RateLimitProperties properties =
                            context.getBean(
                                    RateLimitProperties.class
                            );

                    assertThat(properties.isEnabled())
                            .isFalse();
                });
    }
}
