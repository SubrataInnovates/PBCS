package com.pbcs.cardservice.card.service;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.pbcs.cardservice.card.dto.ActivationOtpResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;
import com.pbcs.cardservice.otp.enums.OtpPurpose;
import com.pbcs.cardservice.otp.service.CardUnblockOtpDelivery;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CardActivationService {

    private final CardLifecycleService lifecycleService;


    public ActivationOtpResponse requestActivationOtp(
            String ownerUserId,
            UUID cardReference) {

        return lifecycleService.requestOtp(
                ownerUserId,
                cardReference,
                OtpPurpose.CARD_ACTIVATION
        );
    }

    public CardSummaryResponse activateCard(
            String ownerUserId,
            UUID cardReference,
            UUID challengeId,
            String otp) {

        return lifecycleService.verifyAndExecute(
                ownerUserId,
                cardReference,
                OtpPurpose.CARD_ACTIVATION,
                challengeId,
                otp
        );
    }
}