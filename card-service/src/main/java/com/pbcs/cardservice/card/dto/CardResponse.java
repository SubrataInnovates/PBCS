
package com.pbcs.cardservice.card.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import com.pbcs.cardservice.card.enums.CardStatus;

public record CardResponse(

    String cardReference,

    String cardHolderName,

    String maskedCardNumber,

    BigDecimal balance,

    String currency,

    CardStatus status,

    LocalDate expiryDate,

    LocalDateTime createdAt

) {}
