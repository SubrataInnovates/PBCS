
package com.pbcs.cardservice.transaction.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.transaction.enums.TransactionType;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "card_transactions")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CardTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "transaction_reference",
            nullable = false, unique = true,
            length = 36, updatable = false)
    private String transactionReference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "card_id",
                nullable = false, updatable = false)
    private Card card;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "transaction_type",
            nullable = false, length = 20,
            updatable = false)
    private TransactionType transactionType;

    @Column(name = "amount", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(name = "balance_before", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal balanceBefore;

    @Column(name = "balance_after", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal balanceAfter;

    @Column(name = "description",
            length = 255, updatable = false)
    private String description;

    @Column(name = "created_at",
            nullable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(
    	    name = "idempotency_key",
    	    length = 64,
    	    nullable = false,
    	    updatable = false
    	)
    	private String idempotencyKey;


    	@JdbcTypeCode(SqlTypes.CHAR)
    	@Column(
    	    name = "request_hash",
    	    length = 64,
    	    nullable = false,
    	    updatable = false
    	)
    	private String requestHash;


private static CardTransaction create(
        Card card,
        TransactionType transactionType,
        BigDecimal amount,
        BigDecimal balanceBefore,
        String description) {

    Objects.requireNonNull(card, "Card is required");

    Objects.requireNonNull(
            transactionType, "Transaction type is required");

    amount = validateMoney(amount);

    if (amount.signum() <= 0) {

        throw new IllegalArgumentException(
                "Amount must be greater than zero");
    }

    balanceBefore = validateMoney(balanceBefore);

    BigDecimal balanceAfter =
            validateMoney(card.getBalance());

    BigDecimal expectedBalance = switch (transactionType) {

        case RELOAD -> balanceBefore.add(amount);

        case DEBIT -> balanceBefore.subtract(amount);
    };

    if (expectedBalance.compareTo(balanceAfter) != 0) {

        throw new IllegalStateException(
                "Transaction balance mismatch");
    }

    if (description != null && description.length() > 255) {

        throw new IllegalArgumentException(
                "Description must not exceed 255 characters");
    }

    CardTransaction transaction = new CardTransaction();

    transaction.transactionReference =
            UUID.randomUUID().toString();

    transaction.card = card;
    transaction.transactionType = transactionType;
    transaction.amount = amount;
    transaction.balanceBefore = balanceBefore;
    transaction.balanceAfter = balanceAfter;
    transaction.description = description;

    return transaction;
}


    private static BigDecimal validateMoney(BigDecimal value) {

        Objects.requireNonNull(value, "Amount is required");

        BigDecimal normalized =
                value.setScale(2, RoundingMode.UNNECESSARY);

        if (normalized.signum() < 0) {
            throw new IllegalArgumentException(
                    "Amount or balance cannot be negative");
        }

        if (normalized.precision() > 19) {
            throw new IllegalArgumentException(
                    "Amount exceeds supported limit");
        }

        return normalized;
    }

    @PrePersist
    private void onCreate() {

        this.createdAt =
                LocalDateTime.now(ZoneOffset.UTC);
    }
    public static CardTransaction create(
            Card card,
            TransactionType transactionType,
            BigDecimal amount,
            BigDecimal balanceBefore,
            String description,
            String idempotencyKey,
            String requestHash) {

        if (idempotencyKey == null
                || !idempotencyKey.matches("[A-Za-z0-9_-]{1,64}")) {

            throw new IllegalArgumentException(
                    "Invalid idempotency key");
        }

        if (requestHash == null
                || !requestHash.matches("[a-f0-9]{64}")) {

            throw new IllegalArgumentException(
                    "Invalid request hash");
        }

        CardTransaction transaction = create(
                card,
                transactionType,
                amount,
                balanceBefore,
                description
        );

        transaction.idempotencyKey = idempotencyKey;
        transaction.requestHash = requestHash;

        return transaction;
    }
}
