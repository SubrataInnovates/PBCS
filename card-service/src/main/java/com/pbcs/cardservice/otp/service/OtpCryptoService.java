
package com.pbcs.cardservice.otp.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.pbcs.cardservice.otp.enums.OtpPurpose;

@Service
public class OtpCryptoService {

    private static final SecureRandom SECURE_RANDOM =
            new SecureRandom();

    private static final String ALGORITHM =
            "HmacSHA256";

    private final SecretKeySpec secretKey;


    // ==========================================
    // INITIALIZE HMAC SECRET KEY
    // ==========================================

    public OtpCryptoService(
            @Value("${pbcs.otp.hmac-secret}")
            String encodedSecret) {

        byte[] keyBytes;

        try {

            keyBytes = Base64.getDecoder()
                    .decode(encodedSecret);

        } catch (IllegalArgumentException ex) {

            throw new IllegalStateException(
                    "Invalid OTP HMAC secret configuration"
            );
        }

        if (keyBytes.length < 32) {

            throw new IllegalStateException(
                    "OTP HMAC secret must be at least 32 bytes"
            );
        }

        this.secretKey = new SecretKeySpec(
                keyBytes,
                ALGORITHM
        );
    }


    // ==========================================
    // GENERATE SECURE SIX-DIGIT OTP
    // ==========================================

    public String generateOtp() {

        int number = SECURE_RANDOM.nextInt(1_000_000);

        return String.format(
                Locale.ROOT,
                "%06d",
                number
        );
    }


    // ==========================================
    // GENERATE UNIQUE CHALLENGE ID
    // ==========================================

    public UUID generateChallengeId() {

        return UUID.randomUUID();
    }


    // ==========================================
    // GENERATE OTP HMAC
    // ==========================================

    public String generateMac(
            String ownerUserId,
            UUID cardReference,
            OtpPurpose purpose,
            UUID challengeId,
            String otp) {

        validateInput(
                ownerUserId,
                cardReference,
                purpose,
                challengeId,
                otp
        );

        // Encode owner ID to avoid delimiter ambiguity

        String encodedOwner =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                            ownerUserId.getBytes(
                                StandardCharsets.UTF_8
                            )
                        );

        String payload =
                "v1"
                + "|" + encodedOwner
                + "|" + cardReference
                + "|" + purpose.name()
                + "|" + challengeId
                + "|" + otp;

        try {

            Mac mac = Mac.getInstance(ALGORITHM);

            mac.init(secretKey);

            byte[] result = mac.doFinal(
                    payload.getBytes(
                        StandardCharsets.UTF_8
                    )
            );

            return HexFormat.of().formatHex(result);

        } catch (GeneralSecurityException ex) {

            throw new IllegalStateException(
                    "Unable to protect OTP",
                    ex
            );
        }
    }


    // ==========================================
    // VALIDATE INPUT
    // ==========================================

    private void validateInput(
            String ownerUserId,
            UUID cardReference,
            OtpPurpose purpose,
            UUID challengeId,
            String otp) {

        if (ownerUserId == null
                || ownerUserId.isBlank()
                || ownerUserId.length() > 128
                || cardReference == null
                || purpose == null
                || challengeId == null
                || otp == null
                || !otp.matches("[0-9]{6}")) {

            throw new IllegalArgumentException(
                    "Invalid OTP protection input"
            );
        }
    }
}
