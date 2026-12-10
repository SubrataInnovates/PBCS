
package com.pbcs.cardservice.transaction.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CardTransactionRequest(

    @NotNull(message = "Amount is required")
    @Positive(message = "Amount must be greater than zero")
    @Digits(
        integer = 17,
        fraction = 2,
        message = "Invalid amount precision"
    )
    BigDecimal amount,

    @Size(
        max = 255,
        message = "Description must not exceed 255 characters"
    )
    String description

) {}
