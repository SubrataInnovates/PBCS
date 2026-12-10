
package com.pbcs.cardservice.card.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCardRequest(

    @NotBlank(message = "Cardholder name is required")
    @Size(
        max = 100,
        message = "Cardholder name must not exceed 100 characters"
    )
    String cardHolderName

) {}

