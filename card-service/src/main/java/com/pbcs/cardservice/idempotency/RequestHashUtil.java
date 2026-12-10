
package com.pbcs.cardservice.idempotency;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.transaction.enums.TransactionType;

public final class RequestHashUtil {

    private static final BigDecimal MAX_SUPPORTED_AMOUNT =
            new BigDecimal("99999999999999999.99");

    private RequestHashUtil() {
    }

    public static String generateHash(
            TransactionType transactionType,
            BigDecimal amount,
            String description) {

        Objects.requireNonNull(transactionType);

        if (amount == null
                || amount.signum() <= 0
                || amount.compareTo(MAX_SUPPORTED_AMOUNT) > 0
                || amount.stripTrailingZeros().scale() > 2) {

            throw new BusinessException(
                    ErrorCode.INVALID_AMOUNT);
        }

        BigDecimal normalizedAmount =
                amount.setScale(2, RoundingMode.UNNECESSARY);

        String normalizedDescription =
                description == null
                        ? "0"
                        : "1" + description;

        String payload =
                "v1\n"
                + transactionType.name() + "\n"
                + normalizedAmount.toPlainString() + "\n"
                + normalizedDescription;

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    payload.getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException ex) {

            throw new IllegalStateException(
                    "SHA-256 algorithm unavailable", ex);
        }
    }
}
