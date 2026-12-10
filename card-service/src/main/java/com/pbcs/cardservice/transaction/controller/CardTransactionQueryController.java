
package com.pbcs.cardservice.transaction.controller;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;
import com.pbcs.cardservice.transaction.dto.TransactionCursorResponse;
import com.pbcs.cardservice.transaction.dto.TransactionPageResponse;
import com.pbcs.cardservice.transaction.service.CardTransactionQueryService;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CardTransactionQueryController {

    private final CardTransactionQueryService queryService;


    // ==========================================
    // OFFSET-BASED PAGINATION
    // ==========================================

    @GetMapping("/cards/{cardReference}/transactions")
    public ResponseEntity<TransactionPageResponse>
            getTransactionHistory(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("cardReference")
            UUID cardReference,

            @RequestParam(name = "page", defaultValue = "0")
            @Min(0) @Max(1000) int page,

            @RequestParam(name = "size", defaultValue = "10")
            @Min(1) @Max(100) int size) {

        TransactionPageResponse response =
                queryService.getTransactionHistory(
                        jwt.getSubject(),
                        cardReference,
                        page,
                        size
                );

        return ResponseEntity.ok(response);
    }


    // ==========================================
    // CURSOR-BASED PAGINATION
    // ==========================================

    @GetMapping("/cards/{cardReference}/transactions/cursor")
    public ResponseEntity<TransactionCursorResponse>
            getTransactionHistoryByCursor(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("cardReference")
            UUID cardReference,

            @RequestParam(name = "cursor", required = false)
            String cursor,

            @RequestParam(name = "size", defaultValue = "10")
            @Min(1) @Max(100) int size) {

        TransactionCursorResponse response =
                queryService.getTransactionHistoryByCursor(
                        jwt.getSubject(),
                        cardReference,
                        cursor,
                        size
                );

        return ResponseEntity.ok(response);
    }


    // ==========================================
    // INDIVIDUAL TRANSACTION DETAILS
    // ==========================================

    @GetMapping("/transactions/{transactionReference}")
    public ResponseEntity<CardTransactionResponse>
            getTransactionByReference(

            @AuthenticationPrincipal Jwt jwt,

            @PathVariable("transactionReference")
            UUID transactionReference) {

        CardTransactionResponse response =
                queryService.getTransactionByReference(
                        jwt.getSubject(),
                        transactionReference
                );

        return ResponseEntity.ok(response);
    }
}

