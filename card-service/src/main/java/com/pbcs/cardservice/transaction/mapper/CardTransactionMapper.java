
package com.pbcs.cardservice.transaction.mapper;

import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;
import com.pbcs.cardservice.transaction.entity.CardTransaction;

import org.springframework.stereotype.Component;

@Component
public class CardTransactionMapper {

    public CardTransactionResponse toResponse(
            CardTransaction transaction) {

        return new CardTransactionResponse(

                transaction.getTransactionReference(),

                transaction.getCard().getCardReference(),

                transaction.getTransactionType(),

                transaction.getAmount(),

                transaction.getBalanceBefore(),

                transaction.getBalanceAfter(),

                transaction.getCard().getCurrency(),

                transaction.getDescription(),

                transaction.getCreatedAt()
        );
    }
}

