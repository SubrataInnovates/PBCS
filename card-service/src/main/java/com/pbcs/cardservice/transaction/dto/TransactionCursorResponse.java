package com.pbcs.cardservice.transaction.dto;

import java.util.List;

public record TransactionCursorResponse(

        List<CardTransactionResponse> content,

        int size,

        boolean hasNext,

        String nextCursor

) {}
