package com.pbcs.cardservice.card.dto;

import java.util.UUID;

public record ActivationOtpResponse(

        UUID challengeId,

        int expiresInSeconds

) {
}