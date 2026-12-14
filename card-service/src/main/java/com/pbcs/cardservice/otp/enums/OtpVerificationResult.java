package com.pbcs.cardservice.otp.enums;

public enum OtpVerificationResult {

    VERIFIED,

    INVALID_OTP,

    CHALLENGE_NOT_FOUND,

    CONTEXT_MISMATCH,

    LOCKED_NOW,

    LOCKED
}