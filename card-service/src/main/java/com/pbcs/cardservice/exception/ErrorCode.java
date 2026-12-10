
package com.pbcs.cardservice.exception;

import org.springframework.http.HttpStatus;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    CARD_NOT_FOUND(
        HttpStatus.NOT_FOUND,
        "Card not found"
    ),

    TRANSACTION_NOT_FOUND(
        HttpStatus.NOT_FOUND,
        "Transaction not found"
    ),

    CARD_NOT_ACTIVE(
        HttpStatus.CONFLICT,
        "Card is not active"
    ),

    CARD_EXPIRED(
        HttpStatus.CONFLICT,
        "Card has expired"
    ),

    INSUFFICIENT_BALANCE(
        HttpStatus.CONFLICT,
        "Insufficient card balance"
    ),

    INVALID_AMOUNT(
        HttpStatus.BAD_REQUEST,
        "Invalid transaction amount"
    ),

    INVALID_CARD_STATUS(
        HttpStatus.CONFLICT,
        "Invalid card status transition"
    ),

    CONCURRENT_UPDATE(
        HttpStatus.CONFLICT,
        "Card was modified by another request"
    ),

    VALIDATION_FAILED(
        HttpStatus.BAD_REQUEST,
        "Request validation failed"
    ),

    MALFORMED_REQUEST(
        HttpStatus.BAD_REQUEST,
        "Invalid request body"
    ),
    INVALID_IDEMPOTENCY_KEY(
    	    HttpStatus.BAD_REQUEST,
    	    "Invalid or missing idempotency key"
    	),

    	IDEMPOTENCY_KEY_CONFLICT(
    	    HttpStatus.CONFLICT,
    	    "Idempotency key already used with a different request"
    	),

    INTERNAL_SERVER_ERROR(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "An unexpected error occurred"
    ),
    TRANSACTION_LIMIT_EXCEEDED(
    	    HttpStatus.BAD_REQUEST,
    	    "Transaction amount exceeds the permitted limit"
    	),

    	BALANCE_LIMIT_EXCEEDED(
    	    HttpStatus.CONFLICT,
    	    "Card balance exceeds the permitted limit"
    	),
	INVALID_CURSOR(
		    HttpStatus.BAD_REQUEST,
		    "Invalid pagination cursor"
		);

    private final HttpStatus status;

    private final String message;
}
