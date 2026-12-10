
package com.pbcs.cardservice.transaction.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.pbcs.cardservice.transaction.enums.TransactionType;

public record CardTransactionResponse(

    String transactionReference,

    String cardReference,

    TransactionType transactionType,

    BigDecimal amount,

    BigDecimal balanceBefore,

    BigDecimal balanceAfter,

    String currency,

    String description,

    LocalDateTime createdAt

) {}
