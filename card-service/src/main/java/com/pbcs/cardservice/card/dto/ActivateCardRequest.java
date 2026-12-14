package com.pbcs.cardservice.card.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ActivateCardRequest(

        @NotNull(message = "Challenge ID is required")
        UUID challengeId,

        @NotBlank(message = "OTP is required")
        @Pattern(
            regexp = "[0-9]{6}",
            message = "OTP must contain exactly six digits"
        )
        String otp

) {

    @Override
    public String toString() {

        return "ActivateCardRequest[challengeId="
                + challengeId
                + ", otp=REDACTED]";
    }
}
