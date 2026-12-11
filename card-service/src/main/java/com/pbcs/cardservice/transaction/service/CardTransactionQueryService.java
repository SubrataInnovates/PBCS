
package com.pbcs.cardservice.transaction.service;

import java.nio.charset.StandardCharsets;
import org.springframework.cache.annotation.Cacheable;

import com.pbcs.cardservice.config.RedisCacheConfig;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pbcs.cardservice.card.repository.CardRepository;
import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;
import com.pbcs.cardservice.transaction.dto.TransactionPageResponse;
import com.pbcs.cardservice.transaction.dto.TransactionCursorResponse;
import com.pbcs.cardservice.transaction.entity.CardTransaction;
import com.pbcs.cardservice.transaction.mapper.CardTransactionMapper;
import com.pbcs.cardservice.transaction.repository.CardTransactionRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CardTransactionQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_PAGE_NUMBER = 1000;

    private final CardRepository cardRepository;

    private final CardTransactionRepository transactionRepository;

    private final CardTransactionMapper transactionMapper;


    // ==========================================
    // OFFSET-BASED PAGINATION
    // ==========================================

    @Transactional(readOnly = true)
    public TransactionPageResponse getTransactionHistory(
            String ownerUserId,
            UUID cardReference,
            int page,
            int size) {

        validateOwner(ownerUserId);

        validatePagination(page, size);

        verifyCardOwnership(ownerUserId, cardReference);

        PageRequest pageable = PageRequest.of(page, size);

        Page<CardTransactionResponse> response =
                transactionRepository.findTransactionHistory(
                        cardReference.toString(),
                        ownerUserId,
                        pageable
                ).map(transactionMapper::toResponse);

        return new TransactionPageResponse(
                response.getContent(),
                response.getNumber(),
                response.getSize(),
                response.getTotalElements(),
                response.getTotalPages(),
                response.isFirst(),
                response.isLast()
        );
    }


    // ==========================================
    // INDIVIDUAL TRANSACTION DETAILS
    // ==========================================


    @Cacheable(
    	    cacheNames = RedisCacheConfig.TRANSACTION_DETAILS,
    	    key = "#p0 + ':' + #p1",
    	    condition = "#p0 != null"
    	        + " && !#p0.isBlank()"
    	        + " && #p0.length() <= 128"
    	        + " && #p1 != null"
    	        + " && !T(org.springframework.transaction.support."
    	        + "TransactionSynchronizationManager)"
    	        + ".isSynchronizationActive()"
    	        + " && !T(org.springframework.transaction.support."
    	        + "TransactionSynchronizationManager)"
    	        + ".isActualTransactionActive()"
    	)
    	@Transactional(readOnly = true)
public CardTransactionResponse getTransactionByReference(
        String ownerUserId,
        UUID transactionReference) {

    validateOwner(ownerUserId);

    if (transactionReference == null) {

        throw new BusinessException(
                ErrorCode.VALIDATION_FAILED
        );
    }

    CardTransaction transaction =
            transactionRepository
                .findByTransactionReferenceAndCard_OwnerUserId(
                    transactionReference.toString(),
                    ownerUserId
                )
                .orElseThrow(() ->
                    new BusinessException(
                        ErrorCode.TRANSACTION_NOT_FOUND
                    )
                );

    return transactionMapper.toResponse(transaction);
}



    // ==========================================
    // CURSOR-BASED PAGINATION
    // ==========================================

    @Transactional(readOnly = true)
    public TransactionCursorResponse getTransactionHistoryByCursor(
            String ownerUserId,
            UUID cardReference,
            String cursor,
            int size) {

        validateOwner(ownerUserId);

        validatePagination(0, size);

        verifyCardOwnership(ownerUserId, cardReference);

        PageRequest pageable = PageRequest.of(0, size);

        Slice<CardTransaction> transactions;

        if (cursor == null) {

            transactions =
                    transactionRepository.findFirstSlice(
                            cardReference.toString(),
                            ownerUserId,
                            pageable
                    );

        } else {

            TransactionCursor decodedCursor =
                    decodeCursor(cursor, cardReference);

            transactions =
                    transactionRepository.findNextSlice(
                            cardReference.toString(),
                            ownerUserId,
                            decodedCursor.createdAt(),
                            decodedCursor.id(),
                            pageable
                    );
        }

        String nextCursor = null;

        if (transactions.hasNext()
                && !transactions.isEmpty()) {

            CardTransaction lastTransaction =
                    transactions.getContent().getLast();

            nextCursor = encodeCursor(
                    cardReference,
                    lastTransaction
            );
        }

        List<CardTransactionResponse> content =
                transactions.getContent()
                        .stream()
                        .map(transactionMapper::toResponse)
                        .toList();

        return new TransactionCursorResponse(
                content,
                size,
                transactions.hasNext(),
                nextCursor
        );
    }


    // ==========================================
    // VERIFY CARD OWNERSHIP
    // ==========================================

    private void verifyCardOwnership(
            String ownerUserId,
            UUID cardReference) {

        if (cardReference == null) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }

        cardRepository.findByCardReferenceAndOwnerUserId(
                cardReference.toString(),
                ownerUserId
        ).orElseThrow(() ->
                new BusinessException(
                        ErrorCode.CARD_NOT_FOUND
                )
        );
    }


    // ==========================================
    // ENCODE CURSOR
    // ==========================================

    private String encodeCursor(
            UUID cardReference,
            CardTransaction transaction) {

        String value =
                cardReference.toString()
                + "|" + transaction.getCreatedAt()
                + "|" + transaction.getId();

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                    value.getBytes(StandardCharsets.UTF_8)
                );
    }


    // ==========================================
    // DECODE CURSOR
    // ==========================================

    private TransactionCursor decodeCursor(
            String cursor,
            UUID cardReference) {

        if (cursor.isBlank() || cursor.length() > 160) {

            throw new BusinessException(
                    ErrorCode.INVALID_CURSOR
            );
        }

        try {

            String decoded = new String(
                    Base64.getUrlDecoder().decode(cursor),
                    StandardCharsets.UTF_8
            );

            String[] parts = decoded.split("\\|", -1);

            if (parts.length != 3
                    || !parts[0].equals(
                            cardReference.toString())) {

                throw new BusinessException(
                        ErrorCode.INVALID_CURSOR
                );
            }

            LocalDateTime createdAt =
                    LocalDateTime.parse(parts[1]);

            long id = Long.parseLong(parts[2]);

            if (id <= 0
                    || createdAt.getYear() < 1000
                    || createdAt.getYear() > 9999
                    || createdAt.getNano() % 1000 != 0) {

                throw new BusinessException(
                        ErrorCode.INVALID_CURSOR
                );
            }

            return new TransactionCursor(createdAt, id);

        } catch (IllegalArgumentException
                | DateTimeParseException ex) {

            throw new BusinessException(
                    ErrorCode.INVALID_CURSOR
            );
        }
    }


    // ==========================================
    // VALIDATE OWNER
    // ==========================================

    private void validateOwner(String ownerUserId) {

        if (ownerUserId == null
                || ownerUserId.isBlank()
                || ownerUserId.length() > 128) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }
    }


    // ==========================================
    // VALIDATE PAGINATION
    // ==========================================

    private void validatePagination(int page, int size) {

        if (page < 0
                || page > MAX_PAGE_NUMBER
                || size < 1
                || size > MAX_PAGE_SIZE) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }
    }


    // ==========================================
    // INTERNAL CURSOR RECORD
    // ==========================================

    private record TransactionCursor(
            LocalDateTime createdAt,
            long id
    ) {}
}
