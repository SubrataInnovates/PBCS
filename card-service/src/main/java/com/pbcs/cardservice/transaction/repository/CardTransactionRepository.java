
package com.pbcs.cardservice.transaction.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.pbcs.cardservice.transaction.entity.CardTransaction;

public interface CardTransactionRepository
        extends Repository<CardTransaction, Long> {

    // Persist a financial transaction
    <S extends CardTransaction> S save(S transaction);


    // Find a specific transaction belonging to a card owner
    @EntityGraph(attributePaths = "card")
    Optional<CardTransaction>
            findByTransactionReferenceAndCard_OwnerUserId(
                    String transactionReference,
                    String ownerUserId);


    // Offset-based pagination
    @EntityGraph(attributePaths = "card")
    @Query("""
            SELECT t FROM CardTransaction t
            WHERE t.card.cardReference = :cardReference
            AND t.card.ownerUserId = :ownerUserId
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    Page<CardTransaction> findTransactionHistory(
            @Param("cardReference") String cardReference,
            @Param("ownerUserId") String ownerUserId,
            Pageable pageable);


    // First page for cursor-based pagination
    @EntityGraph(attributePaths = "card")
    @Query("""
            SELECT t FROM CardTransaction t
            WHERE t.card.cardReference = :cardReference
            AND t.card.ownerUserId = :ownerUserId
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    Slice<CardTransaction> findFirstSlice(
            @Param("cardReference") String cardReference,
            @Param("ownerUserId") String ownerUserId,
            Pageable pageable);


    // Subsequent pages for cursor-based pagination
    @EntityGraph(attributePaths = "card")
    @Query("""
            SELECT t FROM CardTransaction t
            WHERE t.card.cardReference = :cardReference
            AND t.card.ownerUserId = :ownerUserId
            AND (
                t.createdAt < :cursorTime
                OR (
                    t.createdAt = :cursorTime
                    AND t.id < :cursorId
                )
            )
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    Slice<CardTransaction> findNextSlice(
            @Param("cardReference") String cardReference,
            @Param("ownerUserId") String ownerUserId,
            @Param("cursorTime") LocalDateTime cursorTime,
            @Param("cursorId") Long cursorId,
            Pageable pageable);


    // Find existing transaction for idempotency verification
    Optional<CardTransaction> findByCard_IdAndIdempotencyKey(
            Long cardId,
            String idempotencyKey);
}
