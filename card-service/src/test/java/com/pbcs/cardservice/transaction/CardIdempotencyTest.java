
package com.pbcs.cardservice.transaction;

import static org.assertj.core.api.Assertions.*;
import java.sql.SQLException;
import org.springframework.dao.DataAccessException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.card.repository.CardRepository;
import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.transaction.dto.CardTransactionRequest;
import com.pbcs.cardservice.transaction.service.CardTransactionService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
class CardIdempotencyTest {

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.4")
                    .withDatabaseName("pbcs_test_db")
                    .withUsername("test")
                    .withPassword("test");


    @DynamicPropertySource
    static void configureDatabase(
            DynamicPropertyRegistry registry) {

        registry.add("spring.datasource.url",
                MYSQL::getJdbcUrl);

        registry.add("spring.datasource.username",
                MYSQL::getUsername);

        registry.add("spring.datasource.password",
                MYSQL::getPassword);

        registry.add("spring.flyway.url",
                MYSQL::getJdbcUrl);

        registry.add("spring.flyway.user",
                MYSQL::getUsername);

        registry.add("spring.flyway.password",
                MYSQL::getPassword);
    }


    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardTransactionService transactionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    private static final String OWNER = "test-user-101";

    private Card card;


    // ==========================================
    // TEST DATA SETUP
    // ==========================================

    @BeforeEach
    void setUp() {

        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        card = Card.create(
                OWNER,
                "Test Customer",
                "4589",
                today.plusYears(3)
        );

        card.activate(today);

        card = cardRepository.save(card);
    }


    // ==========================================
    // TEST 1: DUPLICATE RELOAD
    // ==========================================

    @Test
    void shouldPreventDuplicateReload() {

        var request = new CardTransactionRequest(
                new BigDecimal("2000.00"),
                "Test reload"
        );

        var first = transactionService.reloadCard(
                OWNER,
                card.getCardReference(),
                "reload-key-001",
                request
        );

        var second = transactionService.reloadCard(
                OWNER,
                card.getCardReference(),
                "reload-key-001",
                request
        );

        assertThat(second.transactionReference())
                .isEqualTo(first.transactionReference());

        assertThat(second.balanceAfter())
                .isEqualByComparingTo("2000.00");

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("2000.00");

        assertThat(getTransactionCount())
                .isEqualTo(1L);
    }


    // ==========================================
    // TEST 2: SAME KEY WITH DIFFERENT AMOUNT
    // ==========================================

    @Test
    void shouldRejectSameKeyWithDifferentAmount() {

        var firstRequest = new CardTransactionRequest(
                new BigDecimal("2000.00"),
                "Test reload"
        );

        var secondRequest = new CardTransactionRequest(
                new BigDecimal("5000.00"),
                "Test reload"
        );

        transactionService.reloadCard(
                OWNER,
                card.getCardReference(),
                "reload-key-002",
                firstRequest
        );

        assertThatThrownBy(() ->
                transactionService.reloadCard(
                        OWNER,
                        card.getCardReference(),
                        "reload-key-002",
                        secondRequest
                ))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> assertThat(ex.getErrorCode())
                                .isEqualTo(
                                    ErrorCode.IDEMPOTENCY_KEY_CONFLICT
                                )
                );

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("2000.00");

        assertThat(getTransactionCount())
                .isEqualTo(1L);
    }


    // ==========================================
    // TEST 3: DUPLICATE DEBIT
    // ==========================================

    @Test
    void shouldPreventDuplicateDebit() {

        transactionService.reloadCard(
                OWNER,
                card.getCardReference(),
                "initial-reload",
                new CardTransactionRequest(
                        new BigDecimal("5000.00"),
                        "Initial reload"
                )
        );

        var request = new CardTransactionRequest(
                new BigDecimal("2000.00"),
                "Test debit"
        );

        var first = transactionService.debitCard(
                OWNER,
                card.getCardReference(),
                "debit-key-001",
                request
        );

        var second = transactionService.debitCard(
                OWNER,
                card.getCardReference(),
                "debit-key-001",
                request
        );

        assertThat(second.transactionReference())
                .isEqualTo(first.transactionReference());

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("3000.00");

        assertThat(getTransactionCount())
                .isEqualTo(2L);
    }


    // ==========================================
    // TEST 4: CONCURRENT DUPLICATE RELOAD
    // ==========================================

    @Test
    void shouldPreventConcurrentDuplicateReload()
            throws Exception {

        var request = new CardTransactionRequest(
                new BigDecimal("2000.00"),
                "Concurrent reload"
        );

        var results = runConcurrently(

            () -> transactionService.reloadCard(
                    OWNER,
                    card.getCardReference(),
                    "concurrent-reload-001",
                    request
            ),

            () -> transactionService.reloadCard(
                    OWNER,
                    card.getCardReference(),
                    "concurrent-reload-001",
                    request
            )
        );

        assertThat(results.get(0).transactionReference())
                .isEqualTo(
                        results.get(1).transactionReference()
                );

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("2000.00");

        assertThat(getTransactionCount())
                .isEqualTo(1L);
    }


    // ==========================================
    // TEST 5: CONCURRENT DOUBLE SPENDING
    // ==========================================

    @Test
    void shouldPreventConcurrentDoubleSpending()
            throws Exception {

        transactionService.reloadCard(
                OWNER,
                card.getCardReference(),
                "initial-reload",
                new CardTransactionRequest(
                        new BigDecimal("5000.00"),
                        "Initial reload"
                )
        );

        var request = new CardTransactionRequest(
                new BigDecimal("4000.00"),
                "Concurrent debit"
        );

        var results = runConcurrently(

            () -> executeDebit(
                    "concurrent-debit-001", request),

            () -> executeDebit(
                    "concurrent-debit-002", request)
        );

        assertThat(results)
                .containsExactlyInAnyOrder(
                        "SUCCESS",
                        "INSUFFICIENT_BALANCE"
                );

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("1000.00");

        assertThat(getTransactionCount())
                .isEqualTo(2L);
    }


    // ==========================================
    // TEST 6: TRANSACTION ROLLBACK AND RETRY
    // ==========================================

    @Test
    void shouldRollbackBalanceAndLedgerOnFailure() {

        transactionService.reloadCard(
                OWNER,
                card.getCardReference(),
                "initial-reload",
                new CardTransactionRequest(
                        new BigDecimal("5000.00"),
                        "Initial reload"
                )
        );

        var request = new CardTransactionRequest(
                new BigDecimal("2000.00"),
                "Rollback test reload"
        );

        TransactionTemplate template =
                new TransactionTemplate(transactionManager);

        template.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        assertThatThrownBy(() ->

            template.executeWithoutResult(status -> {

                transactionService.reloadCard(
                        OWNER,
                        card.getCardReference(),
                        "rollback-key-001",
                        request
                );

                // Execute pending Hibernate SQL
                entityManager.flush();

                // Verify changes before rollback
                assertThat(getDatabaseBalance())
                        .isEqualByComparingTo("7000.00");

                assertThat(getTransactionCount())
                        .isEqualTo(2L);

                // Simulate unexpected system failure
                throw new IllegalStateException(
                        "Simulated transaction failure"
                );
            })

        ).isInstanceOf(IllegalStateException.class)
         .hasMessage("Simulated transaction failure");


        // Verify database after rollback
        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("5000.00");

        assertThat(getTransactionCount())
                .isEqualTo(1L);


        // Retry with the same idempotency key
        var retry = transactionService.reloadCard(
                OWNER,
                card.getCardReference(),
                "rollback-key-001",
                request
        );

        assertThat(retry.balanceAfter())
                .isEqualByComparingTo("7000.00");

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("7000.00");

        assertThat(getTransactionCount())
                .isEqualTo(2L);
    }


    // ==========================================
    // TEST 7: DATABASE UNIQUE CONSTRAINT
    // ==========================================

    @Test
    void shouldRejectDuplicateIdempotencyKeyAtDatabaseLevel() {

        transactionService.reloadCard(
                OWNER,
                card.getCardReference(),
                "duplicate-db-key",
                new CardTransactionRequest(
                        new BigDecimal("2000.00"),
                        "Initial reload"
                )
        );

        // Bypass application-level validation
        assertThatThrownBy(() ->

            jdbcTemplate.update("""
                INSERT INTO card_transactions (
                    transaction_reference,
                    card_id,
                    transaction_type,
                    amount,
                    balance_before,
                    balance_after,
                    description,
                    created_at,
                    idempotency_key,
                    request_hash
                )
                SELECT
                    UUID(),
                    card_id,
                    transaction_type,
                    amount,
                    balance_before,
                    balance_after,
                    description,
                    UTC_TIMESTAMP(6),
                    idempotency_key,
                    request_hash
                FROM card_transactions
                WHERE card_id = ?
                AND idempotency_key = ?
                """,
                card.getId(),
                "duplicate-db-key"
            )

        ).isInstanceOf(DuplicateKeyException.class)
         .hasStackTraceContaining("uk_card_idempotency");

        assertThat(getTransactionCount())
                .isEqualTo(1L);

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("2000.00");
    }


    // ==========================================
    // TEST 8: NEGATIVE BALANCE CONSTRAINT
    // ==========================================

    @Test
    void shouldRejectNegativeBalanceAtDatabaseLevel() {

        assertThatThrownBy(() ->

            jdbcTemplate.update("""
                UPDATE cards
                SET balance = ?
                WHERE id = ?
                """,
                new BigDecimal("-500.00"),
                card.getId()
            )

        ).isInstanceOfSatisfying(
            UncategorizedSQLException.class, ex -> {

                assertThat(ex.getSQLException().getErrorCode())
                        .isEqualTo(3819);

                assertThat(ex.getSQLException().getMessage())
                        .contains("chk_cards_balance");
            }
        );

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("0.00");
    }

    // ==========================================
    // TEST 9: INVALID LEDGER CALCULATION
    // ==========================================

    @Test
    void shouldRejectIncorrectLedgerCalculation() {

        assertThatThrownBy(() ->

            jdbcTemplate.update("""
                INSERT INTO card_transactions (
                    transaction_reference,
                    card_id,
                    transaction_type,
                    amount,
                    balance_before,
                    balance_after,
                    description,
                    created_at,
                    idempotency_key,
                    request_hash
                )
                VALUES (
                    UUID(),
                    ?,
                    'RELOAD',
                    2000.00,
                    0.00,
                    9000.00,
                    'Invalid ledger calculation',
                    UTC_TIMESTAMP(6),
                    'invalid-ledger-key',
                    REPEAT('a', 64)
                )
                """,
                card.getId()
            )

        ).isInstanceOfSatisfying(
            UncategorizedSQLException.class, ex -> {

                assertThat(ex.getSQLException().getErrorCode())
                        .isEqualTo(3819);

                assertThat(ex.getSQLException().getMessage())
                        .contains("chk_transaction_calculation");
            }
        );

        assertThat(getTransactionCount())
                .isEqualTo(0L);

        assertThat(getDatabaseBalance())
                .isEqualByComparingTo("0.00");
    }


    // ==========================================
    // HELPER: GET DATABASE BALANCE
    // ==========================================

    private BigDecimal getDatabaseBalance() {

        return jdbcTemplate.queryForObject(
                "SELECT balance FROM cards WHERE id = ?",
                BigDecimal.class,
                card.getId()
        );
    }


    // ==========================================
    // HELPER: GET TRANSACTION COUNT
    // ==========================================

    private Long getTransactionCount() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM card_transactions
                WHERE card_id = ?
                """,
                Long.class,
                card.getId()
        );
    }


    // ==========================================
    // HELPER: EXECUTE DEBIT
    // ==========================================

    private String executeDebit(
            String idempotencyKey,
            CardTransactionRequest request) {

        try {

            transactionService.debitCard(
                    OWNER,
                    card.getCardReference(),
                    idempotencyKey,
                    request
            );

            return "SUCCESS";

        } catch (BusinessException ex) {

            return ex.getErrorCode().name();
        }
    }


    // ==========================================
    // HELPER: CONCURRENT EXECUTION
    // ==========================================

    private <T> List<T> runConcurrently(
            Callable<T> firstTask,
            Callable<T> secondTask) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<T> first = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Start timeout");
                }

                return firstTask.call();
            });

            Future<T> second = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Start timeout");
                }

                return secondTask.call();
            });

            assertThat(ready.await(10, TimeUnit.SECONDS))
                    .isTrue();

            start.countDown();

            return List.of(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS)
            );

        } finally {

            start.countDown();

            executor.shutdownNow();
        }
    };
    @Test
    void shouldRejectNullIdempotencyKey() {

        assertThatThrownBy(() ->
                insertTransaction(null, "a".repeat(64))
        ).isInstanceOfSatisfying(
                DataAccessException.class, ex -> {

            assertThat(ex.getMostSpecificCause())
                    .isInstanceOfSatisfying(
                            SQLException.class, sqlEx -> {

                assertThat(sqlEx.getErrorCode())
                        .isEqualTo(1048);

                assertThat(sqlEx.getMessage())
                        .contains("idempotency_key");
            });
        });

        assertThat(getTransactionCount())
                .isEqualTo(0L);
    };
    @Test
    void shouldRejectNullRequestHash() {

        assertThatThrownBy(() ->
                insertTransaction("test-null-hash", null)
        ).isInstanceOfSatisfying(
                DataAccessException.class, ex -> {

            assertThat(ex.getMostSpecificCause())
                    .isInstanceOfSatisfying(
                            SQLException.class, sqlEx -> {

                assertThat(sqlEx.getErrorCode())
                        .isEqualTo(1048);

                assertThat(sqlEx.getMessage())
                        .contains("request_hash");
            });
        });

        assertThat(getTransactionCount())
                .isEqualTo(0L);
    };
    private void insertTransaction(
            String idempotencyKey,
            String requestHash) {

        jdbcTemplate.update("""
            INSERT INTO card_transactions (
                transaction_reference,
                card_id,
                transaction_type,
                amount,
                balance_before,
                balance_after,
                description,
                created_at,
                idempotency_key,
                request_hash
            )
            VALUES (
                UUID(),
                ?,
                'RELOAD',
                2000.00,
                0.00,
                2000.00,
                'Database constraint test',
                UTC_TIMESTAMP(6),
                ?,
                ?
            )
            """,
            card.getId(),
            idempotencyKey,
            requestHash
        );
    }
   
}
