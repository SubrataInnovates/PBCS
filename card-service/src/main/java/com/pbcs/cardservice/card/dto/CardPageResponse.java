package com.pbcs.cardservice.card.dto;

import java.util.List;

public record CardPageResponse(

        List<CardSummaryResponse> content,

        int page,

        int size,

        long totalElements,

        int totalPages,

        boolean first,

        boolean last

) {}