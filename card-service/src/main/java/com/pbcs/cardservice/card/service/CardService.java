
package com.pbcs.cardservice.card.service;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Locale;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pbcs.cardservice.card.dto.CardResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;
import com.pbcs.cardservice.card.dto.CreateCardRequest;
import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.card.mapper.CardMapper;
import com.pbcs.cardservice.card.repository.CardRepository;
import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CardService {

    private static final SecureRandom SECURE_RANDOM =
            new SecureRandom();

    private static final int CARD_VALIDITY_YEARS = 3;

    private static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_PAGE_INDEX = 1000;

    private final CardRepository cardRepository;

    private final CardMapper cardMapper;


    @Transactional
    public CardResponse createCard(
            String ownerUserId,
            CreateCardRequest request) {

        validateOwner(ownerUserId);

        if (request == null
                || request.cardHolderName() == null
                || request.cardHolderName().isBlank()
                || request.cardHolderName().length() > 100) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED);
        }

        String lastFourDigits = generateLastFourDigits();

        LocalDate expiryDate = generateExpiryDate();

        Card card = Card.create(
                ownerUserId,
                request.cardHolderName().strip(),
                lastFourDigits,
                expiryDate
        );

        Card savedCard = cardRepository.save(card);

        return cardMapper.toResponse(savedCard);
    }


    @Transactional(readOnly = true)
    public Page<CardSummaryResponse> getMyCards(
            String ownerUserId,
            int page,
            int size) {

        validateOwner(ownerUserId);

        validatePagination(page, size);

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by("id").descending()
        );

        return cardRepository
                .findByOwnerUserId(ownerUserId, pageable)
                .map(cardMapper::toSummary);
    }


    private String generateLastFourDigits() {

        return String.format(
                Locale.ROOT,
                "%04d",
                SECURE_RANDOM.nextInt(10000)
        );
    }


    private LocalDate generateExpiryDate() {

        return YearMonth
                .now(ZoneOffset.UTC)
                .plusYears(CARD_VALIDITY_YEARS)
                .atEndOfMonth();
    }


    private void validatePagination(int page, int size) {

        if (page < 0 || page > MAX_PAGE_INDEX
                || size < 1 || size > MAX_PAGE_SIZE) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED);
        }
    }


    private void validateOwner(String ownerUserId) {

        if (ownerUserId == null
                || ownerUserId.isBlank()
                || ownerUserId.length() > 128) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED);
        }
    }
}

