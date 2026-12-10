
package com.pbcs.cardservice.transaction.service;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.card.repository.CardRepository;
import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.transaction.dto.CardTransactionRequest;
import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;

@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
class CardTransactionQueryServiceTest {

    @Container
    static final MySQLContainer mysql =
            new MySQLContainer("mysql:8.4")
                    .withDatabaseName("pbcs_test_db")
                    .withUsername("test")
                    .withPassword("test");

    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry) {

        registry.add("spring.datasource.url",
                mysql::getJdbcUrl);

        registry.add("spring.datasource.username",
                mysql::getUsername);

        registry.add("spring.datasource.password",
                mysql::getPassword);

        registry.add("spring.flyway.url",
                mysql::getJdbcUrl);

        registry.add("spring.flyway.user",
                mysql::getUsername);

        registry.add("spring.flyway.password",
                mysql::getPassword);
    }

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardTransactionService transactionService;

    @Autowired
    private CardTransactionQueryService queryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String ownerUserId;

    private Card card;

    private UUID cardReference;


    // ==========================================
    // PREPARE TEST DATA
    // ==========================================

    @BeforeEach
    void setUp() {

        ownerUserId = UUID.randomUUID().toString();

        card = createActiveCard(ownerUserId);

        cardReference =
                UUID.fromString(card.getCardReference());
    }


    // ==========================================
    // TEST 1: OFFSET PAGINATION
    // ==========================================

    @Test
    void shouldReturnOffsetBasedHistory() {

        List<CardTransactionResponse> records =
                createTransactions(5);

        makeTimestampsIdentical();

        var response = queryService.getTransactionHistory(
                ownerUserId,
                cardReference,
                0,
                2
        );

        assertThat(response.content()).hasSize(2);

        assertThat(response.totalElements()).isEqualTo(5);

        assertThat(response.totalPages()).isEqualTo(3);

        assertThat(response.first()).isTrue();

        assertThat(response.last()).isFalse();

        assertThat(response.content())
                .extracting(
                    CardTransactionResponse::transactionReference
                )
                .containsExactly(
                    records.get(4).transactionReference(),
                    records.get(3).transactionReference()
                );

        var secondPage =
                queryService.getTransactionHistory(
                        ownerUserId,
                        cardReference,
                        1,
                        2
                );

        assertThat(secondPage.content())
                .extracting(
                    CardTransactionResponse::transactionReference
                )
                .containsExactly(
                    records.get(2).transactionReference(),
                    records.get(1).transactionReference()
                );
    }


    // ==========================================
    // TEST 2: CURSOR PAGINATION AND TIMESTAMP TIES
    // ==========================================

    @Test
    void shouldReturnCursorBasedHistoryWithoutDuplicates() {

        List<CardTransactionResponse> records =
                createTransactions(5);

        makeTimestampsIdentical();

        var first = queryService.getTransactionHistoryByCursor(
                ownerUserId,
                cardReference,
                null,
                2
        );

        assertThat(first.content()).hasSize(2);

        assertThat(first.hasNext()).isTrue();

        assertThat(first.nextCursor()).isNotBlank();

        var second = queryService.getTransactionHistoryByCursor(
                ownerUserId,
                cardReference,
                first.nextCursor(),
                2
        );

        assertThat(second.content()).hasSize(2);

        assertThat(second.hasNext()).isTrue();

        var third = queryService.getTransactionHistoryByCursor(
                ownerUserId,
                cardReference,
                second.nextCursor(),
                2
        );

        assertThat(third.content()).hasSize(1);

        assertThat(third.hasNext()).isFalse();

        assertThat(third.nextCursor()).isNull();

        List<CardTransactionResponse> all =
                new ArrayList<>();

        all.addAll(first.content());
        all.addAll(second.content());
        all.addAll(third.content());

        assertThat(all)
                .extracting(
                    CardTransactionResponse::transactionReference
                )
                .doesNotHaveDuplicates()
                .containsExactly(
                    records.get(4).transactionReference(),
                    records.get(3).transactionReference(),
                    records.get(2).transactionReference(),
                    records.get(1).transactionReference(),
                    records.get(0).transactionReference()
                );
    }


    // ==========================================
    // TEST 3: NEW TRANSACTION DURING PAGINATION
    // ==========================================

    @Test
    void shouldHandleNewTransactionDuringPagination() {

        List<CardTransactionResponse> records =
                createTransactions(4);

        makeTimestampsIdentical();

        var first = queryService.getTransactionHistoryByCursor(
                ownerUserId,
                cardReference,
                null,
                2
        );

        // Insert a newer transaction
        var newTransaction = reloadCard();

        var second = queryService.getTransactionHistoryByCursor(
                ownerUserId,
                cardReference,
                first.nextCursor(),
                2
        );

        assertThat(second.content())
                .extracting(
                    CardTransactionResponse::transactionReference
                )
                .containsExactly(
                    records.get(1).transactionReference(),
                    records.get(0).transactionReference()
                )
                .doesNotContain(
                    newTransaction.transactionReference()
                );

        assertThat(second.hasNext()).isFalse();
    }


    // ==========================================
    // TEST 4: EMPTY TRANSACTION HISTORY
    // ==========================================

    @Test
    void shouldReturnEmptyTransactionHistory() {

        var offset = queryService.getTransactionHistory(
                ownerUserId,
                cardReference,
                0,
                10
        );

        assertThat(offset.content()).isEmpty();

        assertThat(offset.totalElements()).isZero();

        var cursor = queryService.getTransactionHistoryByCursor(
                ownerUserId,
                cardReference,
                null,
                10
        );

        assertThat(cursor.content()).isEmpty();

        assertThat(cursor.hasNext()).isFalse();

        assertThat(cursor.nextCursor()).isNull();
    }


    // ==========================================
    // TEST 5: INDIVIDUAL TRANSACTION DETAILS
    // ==========================================

    @Test
    void shouldReturnIndividualTransaction() {

        var created = reloadCard();

        var response =
                queryService.getTransactionByReference(
                        ownerUserId,
                        UUID.fromString(
                            created.transactionReference()
                        )
                );

        assertThat(response.transactionReference())
                .isEqualTo(created.transactionReference());

        assertThat(response.amount())
                .isEqualByComparingTo("100.00");

        assertThat(response.cardReference())
                .isEqualTo(cardReference.toString());
    }


    // ==========================================
    // TEST 6: UNAUTHORIZED TRANSACTION ACCESS
    // ==========================================

    @Test
    void shouldRejectAnotherUsersTransaction() {

        var created = reloadCard();

        assertThatThrownBy(() ->
                queryService.getTransactionByReference(
                        "another-user",
                        UUID.fromString(
                            created.transactionReference()
                        )
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.TRANSACTION_NOT_FOUND)
        );
    }


    // ==========================================
    // TEST 7: UNAUTHORIZED HISTORY ACCESS
    // ==========================================

    @Test
    void shouldRejectAnotherUsersCardHistory() {

        reloadCard();

        assertThatThrownBy(() ->
                queryService.getTransactionHistory(
                        "another-user",
                        cardReference,
                        0,
                        10
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.CARD_NOT_FOUND)
        );

        assertThatThrownBy(() ->
                queryService.getTransactionHistoryByCursor(
                        "another-user",
                        cardReference,
                        null,
                        10
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.CARD_NOT_FOUND)
        );
    }


    // ==========================================
    // TEST 8: CURSOR BELONGING TO ANOTHER CARD
    // ==========================================

    @Test
    void shouldRejectCursorFromAnotherCard() {

        createTransactions(3);

        makeTimestampsIdentical();

        var first = queryService.getTransactionHistoryByCursor(
                ownerUserId,
                cardReference,
                null,
                2
        );

        Card secondCard = createActiveCard(ownerUserId);

        UUID secondCardReference =
                UUID.fromString(
                        secondCard.getCardReference()
                );

        assertThatThrownBy(() ->
                queryService.getTransactionHistoryByCursor(
                        ownerUserId,
                        secondCardReference,
                        first.nextCursor(),
                        2
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.INVALID_CURSOR)
        );
    }


    // ==========================================
    // TEST 9: INVALID CURSOR
    // ==========================================

    @Test
    void shouldRejectInvalidCursor() {

        assertThatThrownBy(() ->
                queryService.getTransactionHistoryByCursor(
                        ownerUserId,
                        cardReference,
                        "invalid!cursor!",
                        10
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.INVALID_CURSOR)
        );
    }


    // ==========================================
    // TEST 10: INVALID PAGINATION
    // ==========================================

    @Test
    void shouldRejectInvalidPagination() {

        assertThatThrownBy(() ->
                queryService.getTransactionHistory(
                        ownerUserId,
                        cardReference,
                        -1,
                        10
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.VALIDATION_FAILED)
        );

        assertThatThrownBy(() ->
                queryService.getTransactionHistoryByCursor(
                        ownerUserId,
                        cardReference,
                        null,
                        500
                )
        ).isInstanceOfSatisfying(
                BusinessException.class,
                ex -> assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.VALIDATION_FAILED)
        );
    }


    // ==========================================
    // HELPER: CREATE ACTIVE CARD
    // ==========================================

    private Card createActiveCard(String owner) {

        LocalDate today =
                LocalDate.now(ZoneOffset.UTC);

        Card newCard = Card.create(
                owner,
                "Test Customer",
                "1234",
                today.plusYears(3)
        );

        newCard.activate(today);

        return cardRepository.save(newCard);
    }


    // ==========================================
    // HELPER: RELOAD CARD
    // ==========================================

    private CardTransactionResponse reloadCard() {

        return transactionService.reloadCard(
                ownerUserId,
                cardReference.toString(),
                UUID.randomUUID().toString(),
                new CardTransactionRequest(
                        new BigDecimal("100.00"),
                        "Test reload"
                )
        );
    }


    // ==========================================
    // HELPER: CREATE MULTIPLE TRANSACTIONS
    // ==========================================

    private List<CardTransactionResponse>
            createTransactions(int count) {

        List<CardTransactionResponse> records =
                new ArrayList<>();

        for (int i = 0; i < count; i++) {

            records.add(reloadCard());
        }

        return records;
    }


    // ==========================================
    // HELPER: FORCE IDENTICAL TIMESTAMPS
    // ==========================================

    private void makeTimestampsIdentical() {

        jdbcTemplate.update("""
                UPDATE card_transactions
                SET created_at =
                    '2026-01-01 10:00:00.123456'
                WHERE card_id = ?
                """,
                card.getId()
        );
    }
}
