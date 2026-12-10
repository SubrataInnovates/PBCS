package com.pbcs.cardservice.transaction.dto;

import java.util.List;

public record TransactionPageResponse(

        List<CardTransactionResponse> content,

        int page,

        int size,

        long totalElements,

        int totalPages,

        boolean first,

        boolean last

) {}