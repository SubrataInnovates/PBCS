package com.pbcs.cardservice.card.dto;

import com.pbcs.cardservice.card.enums.CardStatus;

public record CardSummaryResponse(

    String cardReference,

    CardStatus status

) {}
