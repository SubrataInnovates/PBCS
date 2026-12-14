
package com.pbcs.cardservice.card.controller;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.pbcs.cardservice.card.dto.ActivateCardRequest;
import com.pbcs.cardservice.card.dto.ActivationOtpResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;
import com.pbcs.cardservice.card.service.CardActivationService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/cards")
@RequiredArgsConstructor
public class CardActivationController {

    private final CardActivationService activationService;


    // ==========================================
    // REQUEST CARD ACTIVATION OTP
    // ==========================================

    @PostMapping("/{cardReference}/activation/otp")
    public ResponseEntity<ActivationOtpResponse>
            requestActivationOtp(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable UUID cardReference) {

        ActivationOtpResponse response =
                activationService.requestActivationOtp(
                        jwt.getSubject(),
                        cardReference
                );

        return ResponseEntity.ok(response);
    }


    // ==========================================
    // VERIFY OTP AND ACTIVATE CARD
    // ==========================================

    @PostMapping("/{cardReference}/activate")
    public ResponseEntity<CardSummaryResponse>
            activateCard(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable UUID cardReference,

            @Valid @RequestBody ActivateCardRequest request) {

        CardSummaryResponse response =
                activationService.activateCard(
                        jwt.getSubject(),
                        cardReference,
                        request.challengeId(),
                        request.otp()
                );

        return ResponseEntity.ok(response);
    }
}
