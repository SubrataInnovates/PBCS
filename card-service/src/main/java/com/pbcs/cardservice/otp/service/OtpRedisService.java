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
import com.pbcs.cardservice.otp.util.OtpRedisKeys;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor
public class OtpRedisService {

    private final StringRedisTemplate redisTemplate;

    private static final DefaultRedisScript<Long> ISSUE_SCRIPT =
            createIssueScript();

    private static DefaultRedisScript<Long> createIssueScript() {

        DefaultRedisScript<Long> script =
                new DefaultRedisScript<>();

        script.setLocation(
                new ClassPathResource("scripts/issue-otp.lua")
        );

        script.setResultType(Long.class);

        return script;
    }

    // ==========================================
    // STORE OTP CHALLENGE
    // ==========================================

    public void storeChallenge(
            String ownerUserId,
            UUID cardReference,
            OtpPurpose purpose,
            UUID challengeId,
            String otpMac) {

        validateInput(
                ownerUserId,
                cardReference,
                purpose,
                challengeId,
                otpMac
        );

        List<String> keys = List.of(
                OtpRedisKeys.challenge(cardReference),
                OtpRedisKeys.cooldown(cardReference),
                OtpRedisKeys.sendCount(cardReference),
                OtpRedisKeys.lock(cardReference)
        );

        Long result;

        try {

            result = redisTemplate.execute(
                    ISSUE_SCRIPT,
                    keys,
                    ownerUserId,
                    cardReference.toString(),
                    purpose.name(),
                    challengeId.toString(),
                    otpMac
            );

        } catch (DataAccessException ex) {

            log.warn(
                "OTP storage failed. Error: {}",
                ex.getClass().getSimpleName()
            );

            throw new BusinessException(
                    ErrorCode.OTP_SERVICE_UNAVAILABLE
            );
        }

        if (Long.valueOf(1).equals(result)) {

            return;
        }

        if (Long.valueOf(2).equals(result)) {

            throw new BusinessException(
                    ErrorCode.OTP_RESEND_COOLDOWN
            );
        }

        if (Long.valueOf(3).equals(result)) {

            throw new BusinessException(
                    ErrorCode.OTP_SEND_LIMIT_EXCEEDED
            );
        }

        // NEW: CHECK OTP VERIFICATION LOCK

        if (Long.valueOf(4).equals(result)) {

            throw new BusinessException(
                    ErrorCode.OTP_VERIFICATION_LOCKED
            );
        }

        throw new BusinessException(
                ErrorCode.OTP_SERVICE_UNAVAILABLE
        );
    }

    // ==========================================
    // VALIDATE INPUT
    // ==========================================

    private void validateInput(
            String ownerUserId,
            UUID cardReference,
            OtpPurpose purpose,
            UUID challengeId,
            String otpMac) {

        if (ownerUserId == null
                || ownerUserId.isBlank()
                || ownerUserId.length() > 128
                || cardReference == null
                || purpose == null
                || challengeId == null
                || otpMac == null
                || !otpMac.matches("[a-f0-9]{64}")) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }
    }
}