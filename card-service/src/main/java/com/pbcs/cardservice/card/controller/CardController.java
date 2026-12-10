
package com.pbcs.cardservice.card.controller;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.pbcs.cardservice.card.dto.CardPageResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;
import com.pbcs.cardservice.card.dto.CreateCardRequest;
import com.pbcs.cardservice.card.service.CardService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/cards")
@RequiredArgsConstructor
public class CardController {

    private final CardService cardService;


    // ==========================================
    // CREATE CARD
    // ==========================================

    @PostMapping
    public ResponseEntity<CardSummaryResponse> createCard(

            @AuthenticationPrincipal Jwt jwt,

            @Valid @RequestBody CreateCardRequest request) {

        String ownerUserId = jwt.getSubject();

        var card = cardService.createCard(
                ownerUserId,
                request
        );

        CardSummaryResponse response =
                new CardSummaryResponse(
                        card.cardReference(),
                        card.status()
                );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }


    // ==========================================
    // GET MY CARDS WITH PAGINATION
    // ==========================================

    @GetMapping
    public ResponseEntity<CardPageResponse> getMyCards(

            @AuthenticationPrincipal Jwt jwt,

            @RequestParam(name = "page", defaultValue = "0")
            @Min(0) @Max(1000) int page,

            @RequestParam(name = "size", defaultValue = "10")
            @Min(1) @Max(100) int size) {

        String ownerUserId = jwt.getSubject();

        Page<CardSummaryResponse> cards =
                cardService.getMyCards(
                        ownerUserId,
                        page,
                        size
                );

        CardPageResponse response =
                new CardPageResponse(
                        cards.getContent(),
                        cards.getNumber(),
                        cards.getSize(),
                        cards.getTotalElements(),
                        cards.getTotalPages(),
                        cards.isFirst(),
                        cards.isLast()
                );

        return ResponseEntity.ok(response);
    }
}
