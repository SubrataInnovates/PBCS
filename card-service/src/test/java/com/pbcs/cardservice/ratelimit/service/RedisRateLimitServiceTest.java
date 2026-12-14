
package com.pbcs.cardservice.ratelimit.service;

import static org.assertj.core.api.Assertions.*;

import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.pbcs.cardservice.ratelimit.dto.RateLimitResult;
import com.pbcs.cardservice.ratelimit.util.RateLimitRedisKeys;

@Testcontainers
class RedisRateLimitServiceTest {

    @Container
    static final GenericContainer<?> redis =
            new GenericContainer<>(
                    DockerImageName.parse("redis:8-alpine")
            ).withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;

    private static StringRedisTemplate redisTemplate;

    private static RedisRateLimitService rateLimitService;

    @BeforeAll
    static void setUp() {

        RedisStandaloneConfiguration config =
                new RedisStandaloneConfiguration(
                        redis.getHost(),
                        redis.getMappedPort(6379)
                );

        connectionFactory =
                new LettuceConnectionFactory(config);

        connectionFactory.afterPropertiesSet();

        connectionFactory.start();

        redisTemplate =
                new StringRedisTemplate(connectionFactory);

        redisTemplate.afterPropertiesSet();

        rateLimitService =
                new RedisRateLimitService(redisTemplate);
    }

    @AfterAll
    static void tearDown() {

        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    // TEST 1: First request should succeed

    @Test
    void shouldAllowFirstRequest() {

        String userId = UUID.randomUUID().toString();

        RateLimitResult result =
                rateLimitService.tryConsume(
                        userId, "reload", 5, 1
                );

        assertThat(result.allowed()).isTrue();

        assertThat(result.remainingTokens())
                .isEqualTo(4);

        assertThat(result.retryAfterSeconds())
                .isZero();
    }

    // TEST 2: Reject exhausted bucket

    @Test
    void shouldRejectWhenBucketIsEmpty() {

        String userId = UUID.randomUUID().toString();

        for (int i = 0; i < 5; i++) {

            RateLimitResult result =
                    rateLimitService.tryConsume(
                            userId, "reload", 5, 1
                    );

            assertThat(result.allowed()).isTrue();
        }

        RateLimitResult rejected =
                rateLimitService.tryConsume(
                        userId, "reload", 5, 1
                );

        assertThat(rejected.allowed()).isFalse();

        assertThat(rejected.remainingTokens())
                .isZero();

        assertThat(rejected.retryAfterSeconds())
                .isBetween(1L, 60L);
    }

    // TEST 3: User isolation

    @Test
    void shouldIsolateUsers() {

        String userOne = UUID.randomUUID().toString();

        String userTwo = UUID.randomUUID().toString();

        rateLimitService.tryConsume(
                userOne, "reload", 1, 1
        );

        assertThat(
                rateLimitService.tryConsume(
                        userOne, "reload", 1, 1
                ).allowed()
        ).isFalse();

        assertThat(
                rateLimitService.tryConsume(
                        userTwo, "reload", 1, 1
                ).allowed()
        ).isTrue();
    }

    // TEST 4: Operation isolation

    @Test
    void shouldIsolateOperations() {

        String userId = UUID.randomUUID().toString();

        rateLimitService.tryConsume(
                userId, "reload", 1, 1
        );

        assertThat(
                rateLimitService.tryConsume(
                        userId, "reload", 1, 1
                ).allowed()
        ).isFalse();

        assertThat(
                rateLimitService.tryConsume(
                        userId, "debit", 1, 1
                ).allowed()
        ).isTrue();
    }

    // TEST 5: Bucket expiration

    @Test
    void shouldSetBucketExpiration() {

        String userId = UUID.randomUUID().toString();

        rateLimitService.tryConsume(
                userId, "reload", 5, 5
        );

        String key = RateLimitRedisKeys.bucket(
                userId, "reload"
        );

        Long ttl = redisTemplate.getExpire(key);

        assertThat(ttl).isBetween(1L, 120L);
    }

    // TEST 6: Token replenishment

    @Test
    void shouldRefillTokens() {

        String userId = UUID.randomUUID().toString();

        rateLimitService.tryConsume(
                userId, "reload", 1, 60
        );

        String key = RateLimitRedisKeys.bucket(
                userId, "reload"
        );

        String lastRefill =
                (String) redisTemplate.opsForHash()
                        .get(key, "last_refill");

        assertThat(lastRefill).isNotNull();

        long previousTime =
                Long.parseLong(lastRefill) - 2000;

        redisTemplate.opsForHash().put(
                key,
                "last_refill",
                String.valueOf(previousTime)
        );

        RateLimitResult result =
                rateLimitService.tryConsume(
                        userId, "reload", 1, 60
                );

        assertThat(result.allowed()).isTrue();
    }

    // TEST 7: Invalid configuration

    @Test
    void shouldRejectInvalidConfiguration() {

        assertThatThrownBy(() ->
                rateLimitService.tryConsume(
                        "test-user", "reload", 0, 10
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
