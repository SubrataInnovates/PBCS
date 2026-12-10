
package com.pbcs.cardservice.transaction.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.card.repository.CardRepository;
import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.idempotency.RequestHashUtil;
import com.pbcs.cardservice.transaction.dto.CardTransactionRequest;
import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;
import com.pbcs.cardservice.transaction.entity.CardTransaction;
import com.pbcs.cardservice.transaction.enums.TransactionType;
import com.pbcs.cardservice.transaction.mapper.CardTransactionMapper;
import com.pbcs.cardservice.transaction.repository.CardTransactionRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CardTransactionService {

    private final CardRepository cardRepository;

    private final CardTransactionRepository transactionRepository;

    private final CardTransactionMapper transactionMapper;


    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CardTransactionResponse reloadCard(
            String ownerUserId,
            String cardReference,
            String idempotencyKey,
            CardTransactionRequest request) {

        return executeTransaction(
                ownerUserId,
                cardReference,
                idempotencyKey,
                request,
                TransactionType.RELOAD
        );
    }


    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CardTransactionResponse debitCard(
            String ownerUserId,
            String cardReference,
            String idempotencyKey,
            CardTransactionRequest request) {

        return executeTransaction(
                ownerUserId,
                cardReference,
                idempotencyKey,
                request,
                TransactionType.DEBIT
        );
    }


    private CardTransactionResponse executeTransaction(
            String ownerUserId,
            String cardReference,
            String idempotencyKey,
            CardTransactionRequest request,
            TransactionType transactionType) {

        // 1. Validate incoming request

        validateRequest(ownerUserId, cardReference, request);

        validateIdempotencyKey(idempotencyKey);


        // 2. Generate request hash

        String requestHash = RequestHashUtil.generateHash(
                transactionType,
                request.amount(),
                request.description()
        );


        // 3. Verify ownership and acquire card lock

        Card card = cardRepository
                .findCardForUpdate(cardReference, ownerUserId)
                .orElseThrow(() ->
                        new BusinessException(
                                ErrorCode.CARD_NOT_FOUND));


        // 4. Search for an existing transaction

        Optional<CardTransaction> existingTransaction =
                transactionRepository
                        .findByCard_IdAndIdempotencyKey(
                                card.getId(),
                                idempotencyKey);


        // 5. Handle duplicate requests

        if (existingTransaction.isPresent()) {

            CardTransaction existing =
                    existingTransaction.get();

            if (!requestHash.equals(existing.getRequestHash())) {

                throw new BusinessException(
                        ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
            }

            return transactionMapper.toResponse(existing);
        }


        // 6. Capture original balance

        BigDecimal balanceBefore = card.getBalance();

        LocalDate today = LocalDate.now(ZoneOffset.UTC);


        // 7. Execute financial operation

        switch (transactionType) {

            case RELOAD ->
                    card.reload(request.amount(), today);

            case DEBIT ->
                    card.debit(request.amount(), today);
        }


        // 8. Create ledger with idempotency details

        CardTransaction transaction =
                CardTransaction.create(
                        card,
                        transactionType,
                        request.amount(),
                        balanceBefore,
                        request.description(),
                        idempotencyKey,
                        requestHash
                );


        // 9. Persist financial transaction

        CardTransaction savedTransaction =
                transactionRepository.save(transaction);


        // 10. Return response

        return transactionMapper.toResponse(savedTransaction);
    }


    private void validateIdempotencyKey(String key) {

        if (key == null
                || !key.matches("[A-Za-z0-9_-]{1,64}")) {

            throw new BusinessException(
                    ErrorCode.INVALID_IDEMPOTENCY_KEY);
        }
    }


    private void validateRequest(
            String ownerUserId,
            String cardReference,
            CardTransactionRequest request) {

        if (ownerUserId == null
                || ownerUserId.isBlank()
                || ownerUserId.length() > 128
                || cardReference == null
                || cardReference.isBlank()
                || cardReference.length() != 36
                || request == null) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED);
        }

        if (request.description() != null
                && request.description().length() > 255) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED);
        }
    }
}
