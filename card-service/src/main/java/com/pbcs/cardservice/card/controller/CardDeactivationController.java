package com.pbcs.cardservice.card.controller;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import org.springframework.web.bind.annotation.*;

import com.pbcs.cardservice.card.dto.ActivateCardRequest;
import com.pbcs.cardservice.card.dto.ActivationOtpResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;
import com.pbcs.cardservice.card.service.CardLifecycleService;
import com.pbcs.cardservice.otp.enums.OtpPurpose;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/cards")
@RequiredArgsConstructor
public class CardDeactivationController {

    private final CardLifecycleService lifecycleService;


    @PostMapping("/{cardReference}/deactivation/otp")
    public ResponseEntity<ActivationOtpResponse>
            requestDeactivationOtp(

            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID cardReference) {

        return ResponseEntity.ok(
                lifecycleService.requestOtp(
                        jwt.getSubject(),
                        cardReference,
                        OtpPurpose.CARD_DEACTIVATION
                )
        );
    }


    @PostMapping("/{cardReference}/deactivate")
    public ResponseEntity<CardSummaryResponse>
            deactivateCard(

            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID cardReference,
            @Valid @RequestBody ActivateCardRequest request) {

        return ResponseEntity.ok(
                lifecycleService.verifyAndExecute(
                        jwt.getSubject(),
                        cardReference,
                        OtpPurpose.CARD_DEACTIVATION,
                        request.challengeId(),
                        request.otp()
                )
        );
    }
}