
package com.pbcs.cardservice.otp.service;

import java.util.List;
import java.util.UUID;

import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.otp.enums.OtpPurpose;
import com.pbcs.cardservice.otp.enums.OtpVerificationResult;
import com.pbcs.cardservice.otp.util.OtpRedisKeys;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor
public class OtpVerificationService {

    private final StringRedisTemplate redisTemplate;

    private final OtpCryptoService otpCryptoService;

    private static final DefaultRedisScript<Long> VERIFY_SCRIPT =
            createVerifyScript();


    private static DefaultRedisScript<Long> createVerifyScript() {

        DefaultRedisScript<Long> script =
                new DefaultRedisScript<>();

        script.setLocation(
                new ClassPathResource(
                        "scripts/verify-otp.lua"
                )
        );

        script.setResultType(Long.class);

        return script;
    }


    public OtpVerificationResult verifyOtp(
            String ownerUserId,
            UUID cardReference,
            OtpPurpose purpose,
            UUID challengeId,
            String otp) {

        String calculatedMac;

        try {

            calculatedMac =
                    otpCryptoService.generateMac(
                            ownerUserId,
                            cardReference,
                            purpose,
                            challengeId,
                            otp
                    );

        } catch (IllegalArgumentException ex) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }


        List<String> keys = List.of(
                OtpRedisKeys.challenge(cardReference),
                OtpRedisKeys.failedAttempts(cardReference),
                OtpRedisKeys.lock(cardReference)
        );


        Long result;

        try {

            result = redisTemplate.execute(
                    VERIFY_SCRIPT,
                    keys,
                    ownerUserId,
                    cardReference.toString(),
                    purpose.name(),
                    challengeId.toString(),
                    calculatedMac
            );

        } catch (DataAccessException ex) {

            log.warn(
                    "OTP verification failed. Error: {}",
                    ex.getClass().getSimpleName()
            );

            throw new BusinessException(
                    ErrorCode.OTP_SERVICE_UNAVAILABLE
            );
        }


        if (result == null) {

            throw new BusinessException(
                    ErrorCode.OTP_SERVICE_UNAVAILABLE
            );
        }


        return switch (result.intValue()) {

            case 1 -> OtpVerificationResult.VERIFIED;

            case 2 -> OtpVerificationResult.INVALID_OTP;

            case 3 ->
                OtpVerificationResult.CHALLENGE_NOT_FOUND;

            case 4 ->
                OtpVerificationResult.CONTEXT_MISMATCH;

            case 5 -> OtpVerificationResult.LOCKED_NOW;

            case 6 -> OtpVerificationResult.LOCKED;

            default -> throw new BusinessException(
                    ErrorCode.OTP_SERVICE_UNAVAILABLE
            );
        };
    }
}
