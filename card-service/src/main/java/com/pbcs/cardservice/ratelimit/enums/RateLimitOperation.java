package com.pbcs.cardservice.ratelimit.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum RateLimitOperation {

    CREATE_CARD("create-card"),

    LIST_CARDS("list-cards"),

    RELOAD("reload"),

    DEBIT("debit"),

    TRANSACTION_HISTORY("transaction-history"),

    OTP_REQUEST("otp-request"),

    OTP_VERIFY("otp-verify");

    private final String key;
}