
package com.pbcs.cardservice.transaction.controller;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.pbcs.cardservice.transaction.dto.CardTransactionRequest;
import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;
import com.pbcs.cardservice.transaction.service.CardTransactionService;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/cards")
@RequiredArgsConstructor
public class CardTransactionController {

    private final CardTransactionService transactionService;


    // ==========================================
    // RELOAD CARD
    // ==========================================

    @PostMapping("/{cardReference}/reload")
    public ResponseEntity<CardTransactionResponse> reloadCard(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("cardReference")
            UUID cardReference,

            @RequestHeader("Idempotency-Key")
            String idempotencyKey,

            @Valid @RequestBody
            CardTransactionRequest request) {

        String ownerUserId = jwt.getSubject();

        CardTransactionResponse response =
                transactionService.reloadCard(
                        ownerUserId,
                        cardReference.toString(),
                        idempotencyKey,
                        request
                );

        return ResponseEntity.ok(response);
    }


    // ==========================================
    // DEBIT CARD
    // ==========================================

    @PostMapping("/{cardReference}/debit")
    public ResponseEntity<CardTransactionResponse> debitCard(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("cardReference")
            UUID cardReference,

            @RequestHeader("Idempotency-Key")
            String idempotencyKey,

            @Valid @RequestBody
            CardTransactionRequest request) {

        String ownerUserId = jwt.getSubject();

        CardTransactionResponse response =
                transactionService.debitCard(
                        ownerUserId,
                        cardReference.toString(),
                        idempotencyKey,
                        request
                );

        return ResponseEntity.ok(response);
    }
}
