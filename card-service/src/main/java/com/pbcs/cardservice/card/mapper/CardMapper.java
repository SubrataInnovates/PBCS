package com.pbcs.cardservice.card.mapper;

import org.springframework.stereotype.Component;

import com.pbcs.cardservice.card.dto.CardResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;
import com.pbcs.cardservice.card.entity.Card;

@Component
public class CardMapper {

    public CardResponse toResponse(Card card) {

        return new CardResponse(
                card.getCardReference(),
                card.getCardHolderName(),
                maskCardNumber(card.getLastFourDigits()),
                card.getBalance(),
                card.getCurrency(),
                card.getStatus(),
                card.getExpiryDate(),
                card.getCreatedAt()
        );
    }

    public CardSummaryResponse toSummary(Card card) {

        return new CardSummaryResponse(
                card.getCardReference(),
                card.getStatus()
        );
    }

    private String maskCardNumber(String lastFourDigits) {

        return "**** **** **** " + lastFourDigits;
    }
}