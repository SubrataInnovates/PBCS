package com.pbcs.cardservice.ratelimit.service;

import static org.assertj.core.api.Assertions.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.IntFunction;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.pbcs.cardservice.ratelimit.dto.RateLimitResult;
import com.pbcs.cardservice.ratelimit.util.RateLimitRedisKeys;

@Testcontainers
class RedisRateLimitConcurrencyTest {

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(
            DockerImageName.parse("redis:8-alpine")).withExposedPorts(6379);

    private static LettuceConnectionFactory factoryOne;
    private static LettuceConnectionFactory factoryTwo;
    private static StringRedisTemplate redisTemplate;
    private static RedisRateLimitService serviceOne;
    private static RedisRateLimitService serviceTwo;

    @BeforeAll
    static void setUp() {
        factoryOne = createConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        factoryTwo = createConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        redisTemplate = createTemplate(factoryOne);
        serviceOne = new RedisRateLimitService(redisTemplate);
        serviceTwo = new RedisRateLimitService(createTemplate(factoryTwo));
    }

    private static LettuceConnectionFactory createConnectionFactory(String host, int port) {
        var config = new RedisStandaloneConfiguration(host, port);
        var clientConfig = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofSeconds(2))
                .shutdownTimeout(Duration.ofMillis(100)).build();
        var factory = new LettuceConnectionFactory(config, clientConfig);
        factory.afterPropertiesSet();
        factory.start();
        return factory;
    }

    private static StringRedisTemplate createTemplate(LettuceConnectionFactory factory) {
        var template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
        return template;
    }

    @AfterAll
    static void tearDown() {
        try {
            if (factoryOne != null) factoryOne.destroy();
        } finally {
            if (factoryTwo != null) factoryTwo.destroy();
        }
    }

    // 1. Atomic consumption under concurrent traffic.
    @Test
    void shouldPreventConcurrentTokenOverConsumption() throws Exception {
        String user = UUID.randomUUID().toString();
        var results = executeConcurrently(100,
                i -> serviceOne.tryConsume(user, "reload", 10, 1));
        assertRequestCounts(results, 10, 90);
    }

    // 2. Independent clients share one Redis bucket.
    @Test
    void shouldShareBucketAcrossServiceInstances() throws Exception {
        String user = UUID.randomUUID().toString();
        var results = executeConcurrently(100,
                i -> (i % 2 == 0 ? serviceOne : serviceTwo)
                        .tryConsume(user, "reload", 10, 1));
        assertRequestCounts(results, 10, 90);
    }

    // 3. Different users retain independent limits.
    @Test
    void shouldIsolateConcurrentUsers() throws Exception {
        String userOne = UUID.randomUUID().toString();
        String userTwo = UUID.randomUUID().toString();
        var results = executeConcurrently(40, i -> serviceOne.tryConsume(
                i % 2 == 0 ? userOne : userTwo, "reload", 5, 1));
        long one = 0, two = 0;
        for (int i = 0; i < results.size(); i++) {
            if (results.get(i).allowed()) {
                if (i % 2 == 0) one++; else two++;
            }
        }
        assertThat(one).isEqualTo(5);
        assertThat(two).isEqualTo(5);
        assertRequestCounts(results, 10, 30);
    }

    // 4. An expired bucket is recreated.
    @Test
    void shouldRecreateExpiredBucket() throws Exception {
        String user = UUID.randomUUID().toString();
        assertThat(serviceOne.tryConsume(user, "reload", 1, 1).allowed()).isTrue();
        String key = RateLimitRedisKeys.bucket(user, "reload");
        assertThat(redisTemplate.getExpire(key)).isPositive();
        // Shorten TTL only in this temporary test Redis instance.
        assertThat(redisTemplate.expire(key, Duration.ofMillis(100))).isTrue();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (Boolean.TRUE.equals(redisTemplate.hasKey(key)) && System.nanoTime() < deadline) {
            Thread.sleep(25);
        }
        assertThat(redisTemplate.hasKey(key)).isFalse();
        var result = serviceOne.tryConsume(user, "reload", 1, 1);
        assertThat(result.allowed()).isTrue();
        assertThat(result.remainingTokens()).isZero();
    }

    // 5. Refill cannot exceed the bucket capacity.
    @Test
    void shouldNotRefillBeyondBucketCapacity() throws Exception {
        String user = UUID.randomUUID().toString();
        serviceOne.tryConsume(user, "reload", 5, 1);
        String key = RateLimitRedisKeys.bucket(user, "reload");
        Object lastRefill = redisTemplate.opsForHash().get(key, "last_refill");
        assertThat(lastRefill).isNotNull();
        redisTemplate.opsForHash().put(key, "last_refill",
                String.valueOf(Long.parseLong(lastRefill.toString()) - 3_600_000));
        var results = executeConcurrently(20,
                i -> serviceOne.tryConsume(user, "reload", 5, 1));
        assertRequestCounts(results, 5, 15);
    }

    // 6. An actual connection failure propagates to the caller.
    @Test
    void shouldPropagateRedisConnectionFailure() {
        GenericContainer<?> isolatedRedis = new GenericContainer<>(
                DockerImageName.parse("redis:8-alpine")).withExposedPorts(6379);
        LettuceConnectionFactory factory = null;
        try {
            isolatedRedis.start();
            factory = createConnectionFactory(isolatedRedis.getHost(), isolatedRedis.getMappedPort(6379));
            var service = new RedisRateLimitService(createTemplate(factory));
            String user = UUID.randomUUID().toString();
            assertThat(service.tryConsume(user, "reload", 5, 1).allowed()).isTrue();
            isolatedRedis.stop();
            assertThatThrownBy(() -> service.tryConsume(user, "reload", 5, 1))
                    .isInstanceOf(DataAccessException.class);
        } finally {
            try {
                if (factory != null) factory.destroy();
            } finally {
                isolatedRedis.stop();
            }
        }
    }

    // 7. The client recovers after a temporary Redis interruption.
    @Test
    void shouldRecoverAfterRedisResumes() throws Exception {
        String user = UUID.randomUUID().toString();
        assertThat(serviceOne.tryConsume(user, "reload", 5, 1).allowed()).isTrue();
        var docker = DockerClientFactory.instance().client();
        String containerId = redis.getContainerId();
        docker.pauseContainerCmd(containerId).exec();
        try {
            assertThatThrownBy(() -> serviceOne.tryConsume(user, "reload", 5, 1))
                    .isInstanceOf(DataAccessException.class);
        } finally {
            docker.unpauseContainerCmd(containerId).exec();
        }
        // A timed-out command may still execute. Use a fresh bucket.
        var recovered = serviceOne.tryConsume(UUID.randomUUID().toString(), "reload", 5, 1);
        assertThat(recovered.allowed()).isTrue();
        assertThat(recovered.remainingTokens()).isEqualTo(4);
    }

    private List<RateLimitResult> executeConcurrently(int count,
            IntFunction<RateLimitResult> action) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(20);
        CountDownLatch startSignal = new CountDownLatch(1);
        List<Future<RateLimitResult>> futures = new ArrayList<>();
        List<RateLimitResult> results = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                final int index = i;
                futures.add(executor.submit(() -> {
                    if (!startSignal.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Start signal timed out");
                    }
                    return action.apply(index);
                }));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            startSignal.countDown();
            for (var future : futures) {
                long remaining = deadline - System.nanoTime();
                assertThat(remaining).isPositive();
                results.add(future.get(remaining, TimeUnit.NANOSECONDS));
            }
            return results;
        } finally {
            startSignal.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private void assertRequestCounts(List<RateLimitResult> results,
            long expectedAllowed, long expectedRejected) {
        assertThat(results.stream().filter(RateLimitResult::allowed).count())
                .isEqualTo(expectedAllowed);
        assertThat(results.stream().filter(r -> !r.allowed()).count())
                .isEqualTo(expectedRejected);
        assertThat(results).allSatisfy(result -> {
            assertThat(result.remainingTokens()).isNotNegative();
            if (result.allowed()) {
                assertThat(result.retryAfterSeconds()).isZero();
            } else {
                assertThat(result.retryAfterSeconds()).isPositive();
            }
        });
    }
}
