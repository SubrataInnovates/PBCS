
package com.pbcs.cardservice.card.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.card.enums.CardStatus;

import jakarta.persistence.LockModeType;

public interface CardRepository extends Repository<Card, Long> {

    // Save a card
    <S extends Card> S save(S card);

    // Find a card belonging to a specific user
    Optional<Card> findByCardReferenceAndOwnerUserId(
            String cardReference,
            String ownerUserId);

    // Find all cards belonging to a user with pagination
    Page<Card> findByOwnerUserId(
            String ownerUserId,
            Pageable pageable);

    // Find cards by owner and status with pagination
    Page<Card> findByOwnerUserIdAndStatus(
            String ownerUserId,
            CardStatus status,
            Pageable pageable);

    // Count cards belonging to a user
    long countByOwnerUserId(String ownerUserId);

    // Lock a card for financial operations
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c FROM Card c
            WHERE c.cardReference = :cardReference
            AND c.ownerUserId = :ownerUserId
            """)
    Optional<Card> findCardForUpdate(
            @Param("cardReference") String cardReference,
            @Param("ownerUserId") String ownerUserId);

}

