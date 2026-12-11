
package com.pbcs.cardservice.cache;

import static org.assertj.core.api.Assertions.*;
import org.testcontainers.DockerClientFactory;
import org.springframework.data.redis.core.RedisCallback;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.card.repository.CardRepository;
import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.transaction.dto.CardTransactionRequest;
import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;
import com.pbcs.cardservice.transaction.service.CardTransactionService;
import com.pbcs.cardservice.transaction.service.CardTransactionQueryService;

import jakarta.persistence.EntityManagerFactory;

@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
class RedisCacheIntegrationTest {

    // MySQL Testcontainer

    @Container
    static final MySQLContainer mysql =
            new MySQLContainer("mysql:8.4")
                    .withDatabaseName("pbcs_test_db")
                    .withUsername("test")
                    .withPassword("test");


    // Redis Testcontainer

    @Container
    static final GenericContainer<?> redis =
            new GenericContainer<>(
                    DockerImageName.parse("redis:8-alpine")
            ).withExposedPorts(6379);


    // Configure dynamic properties

    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry) {

        // MySQL

        registry.add("spring.datasource.url",
                mysql::getJdbcUrl);

        registry.add("spring.datasource.username",
                mysql::getUsername);

        registry.add("spring.datasource.password",
                mysql::getPassword);

        // Flyway

        registry.add("spring.flyway.url",
                mysql::getJdbcUrl);

        registry.add("spring.flyway.user",
                mysql::getUsername);

        registry.add("spring.flyway.password",
                mysql::getPassword);

        // Redis

        registry.add("spring.data.redis.host",
                redis::getHost);

        registry.add("spring.data.redis.port",
                () -> redis.getMappedPort(6379));

        // Enable caching specifically for this test

        registry.add("pbcs.cache.enabled",
                () -> true);

        // Enable Hibernate SQL statistics

        registry.add(
                "spring.jpa.properties.hibernate.generate_statistics",
                () -> true
        );
    }


    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardTransactionService transactionService;

    @Autowired
    private CardTransactionQueryService queryService;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;


    private String ownerUserId;

    private UUID transactionReference;

    private String cacheKey;

    private Statistics statistics;


    // ==========================================
    // PREPARE TEST DATA
    // ==========================================

    @BeforeEach
    void setUp() {

        ownerUserId = UUID.randomUUID().toString();

        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        Card card = Card.create(
                ownerUserId,
                "Test Customer",
                "1234",
                today.plusYears(3)
        );

        card.activate(today);

        card = cardRepository.save(card);

        CardTransactionResponse transaction =
                transactionService.reloadCard(
                        ownerUserId,
                        card.getCardReference(),
                        UUID.randomUUID().toString(),
                        new CardTransactionRequest(
                                new BigDecimal("1000.00"),
                                "Cache test"
                        )
                );

        transactionReference = UUID.fromString(
                transaction.transactionReference()
        );

        cacheKey = buildCacheKey(
                ownerUserId,
                transactionReference
        );

        statistics = entityManagerFactory
                .unwrap(SessionFactory.class)
                .getStatistics();

        statistics.clear();
    }


    // ==========================================
    // TEST 1: CACHE MISS AND JSON SERIALIZATION
    // ==========================================

    @Test
    void shouldStoreTransactionInRedis() {

        assertThat(redisTemplate.hasKey(cacheKey))
                .isFalse();

        var response =
                queryService.getTransactionByReference(
                        ownerUserId,
                        transactionReference
                );

        assertThat(response).isNotNull();

        assertThat(redisTemplate.hasKey(cacheKey))
                .isTrue();

        String cachedJson =
                redisTemplate.opsForValue().get(cacheKey);

        assertThat(cachedJson)
                .isNotBlank()
                .contains(transactionReference.toString())
                .contains("RELOAD")
                .contains("1000");

        assertThat(statistics.getPrepareStatementCount())
                .isGreaterThan(0);
    }


    // ==========================================
    // TEST 2: CACHE HIT AVOIDS DATABASE QUERY
    // ==========================================

    @Test
    void shouldReturnCachedTransactionWithoutDatabaseQuery() {

        // First request: cache miss

        var first =
                queryService.getTransactionByReference(
                        ownerUserId,
                        transactionReference
                );

        long queryCountAfterFirstRequest =
                statistics.getPrepareStatementCount();

        assertThat(queryCountAfterFirstRequest)
                .isGreaterThan(0);

        // Second request: cache hit

        var second =
                queryService.getTransactionByReference(
                        ownerUserId,
                        transactionReference
                );

        assertThat(second).isEqualTo(first);

        long queryCountAfterSecondRequest =
                statistics.getPrepareStatementCount();

        assertThat(queryCountAfterSecondRequest)
                .isEqualTo(queryCountAfterFirstRequest);
    }


    // ==========================================
    // TEST 3: VERIFY CACHE TTL
    // ==========================================

    @Test
    void shouldSetRandomizedCacheTTL() {

        queryService.getTransactionByReference(
                ownerUserId,
                transactionReference
        );

        Long ttl = redisTemplate.getExpire(
                cacheKey,
                TimeUnit.SECONDS
        );

        assertThat(ttl)
                .isNotNull()
                .isBetween(230L, 300L);
    }


    // ==========================================
    // TEST 4: CACHE EXPIRATION
    // ==========================================

    @Test
    void shouldReloadFromDatabaseAfterCacheExpiration()
            throws InterruptedException {

        queryService.getTransactionByReference(
                ownerUserId,
                transactionReference
        );

        // Shorten TTL for testing purposes

        assertThat(
                redisTemplate.expire(
                        cacheKey,
                        Duration.ofSeconds(1)
                )
        ).isTrue();

        // Wait until Redis expires the key

        long deadline =
                System.nanoTime()
                + TimeUnit.SECONDS.toNanos(5);

        while (Boolean.TRUE.equals(
                    redisTemplate.hasKey(cacheKey))
                && System.nanoTime() < deadline) {

            Thread.sleep(100);
        }

        assertThat(redisTemplate.hasKey(cacheKey))
                .isFalse();

        statistics.clear();

        // Next request must retrieve data from MySQL

        queryService.getTransactionByReference(
                ownerUserId,
                transactionReference
        );

        assertThat(statistics.getPrepareStatementCount())
                .isGreaterThan(0);

        assertThat(redisTemplate.hasKey(cacheKey))
                .isTrue();
    }


    // ==========================================
    // TEST 5: CUSTOMER CACHE ISOLATION
    // ==========================================

    @Test
    void shouldPreventAnotherUserFromAccessingCachedTransaction() {

        // Populate the actual owner's cache

        queryService.getTransactionByReference(
                ownerUserId,
                transactionReference
        );

        String anotherUser = UUID.randomUUID().toString();

        assertThatThrownBy(() ->
                queryService.getTransactionByReference(
                        anotherUser,
                        transactionReference
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(
                        ErrorCode.TRANSACTION_NOT_FOUND
                    )
        );

        String unauthorizedCacheKey =
                buildCacheKey(
                        anotherUser,
                        transactionReference
                );

        assertThat(
                redisTemplate.hasKey(unauthorizedCacheKey)
        ).isFalse();

        assertThat(
                redisTemplate.hasKey(cacheKey)
        ).isTrue();
    }


    // ==========================================
    // TEST 6: DO NOT CACHE FAILED LOOKUPS
    // ==========================================

    @Test
    void shouldNotCacheMissingTransaction() {

        UUID missingReference = UUID.randomUUID();

        assertThatThrownBy(() ->
                queryService.getTransactionByReference(
                        ownerUserId,
                        missingReference
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(
                        ErrorCode.TRANSACTION_NOT_FOUND
                    )
        );

        String missingCacheKey =
                buildCacheKey(
                        ownerUserId,
                        missingReference
                );

        assertThat(
                redisTemplate.hasKey(missingCacheKey)
        ).isFalse();
    }


    // ==========================================
    // HELPER: BUILD CACHE KEY
    // ==========================================

    private String buildCacheKey(
            String owner,
            UUID reference) {

        return "pbcs:card-service:v1:"
                + "transaction-details::"
                + owner
                + ":"
                + reference;
    }

@Test
void shouldFallbackToDatabaseWhenRedisUnavailable() {

    // Populate the cache and obtain expected response

    var expected =
            queryService.getTransactionByReference(
                    ownerUserId,
                    transactionReference
            );

    assertThat(redisTemplate.hasKey(cacheKey))
            .isTrue();

    // Remove cached data

    redisTemplate.delete(cacheKey);

    statistics.clear();

    var dockerClient =
            DockerClientFactory.instance().client();

    String containerId = redis.getContainerId();

    // Simulate Redis becoming unresponsive

    dockerClient.pauseContainerCmd(containerId).exec();

    try {

        var response =
                queryService.getTransactionByReference(
                        ownerUserId,
                        transactionReference
                );

        // Verify correct response

        assertThat(response).isEqualTo(expected);

        // Verify MySQL was queried

        assertThat(
                statistics.getPrepareStatementCount()
        ).isGreaterThan(0);

    } finally {

        // Restore Redis even if the test fails

        dockerClient.unpauseContainerCmd(containerId)
                .exec();
    }

    // Verify Redis recovery

    String pong = redisTemplate.execute(
            (RedisCallback<String>)
                    connection -> connection.ping()
    );

    assertThat(pong).isEqualTo("PONG");

    redisTemplate.delete(cacheKey);

    // Verify caching resumes

    queryService.getTransactionByReference(
            ownerUserId,
            transactionReference
    );

    assertThat(redisTemplate.hasKey(cacheKey))
            .isTrue();
}

@Test
void shouldRejectUnauthorizedAccessDuringRedisFailure() {

    // Populate cache for the actual owner

    queryService.getTransactionByReference(
            ownerUserId,
            transactionReference
    );

    String anotherUser =
            UUID.randomUUID().toString();

    var dockerClient =
            DockerClientFactory.instance().client();

    String containerId = redis.getContainerId();

    dockerClient.pauseContainerCmd(containerId).exec();

    try {

        assertThatThrownBy(() ->
                queryService.getTransactionByReference(
                        anotherUser,
                        transactionReference
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                        .isEqualTo(
                            ErrorCode.TRANSACTION_NOT_FOUND
                        )
        );

    } finally {

        dockerClient.unpauseContainerCmd(containerId)
                .exec();
    }
}

}
