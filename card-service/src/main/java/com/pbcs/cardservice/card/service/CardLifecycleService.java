
package com.pbcs.cardservice.card.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.pbcs.cardservice.card.dto.ActivationOtpResponse;
import com.pbcs.cardservice.card.dto.CardResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;

import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.card.enums.CardStatus;
import com.pbcs.cardservice.card.mapper.CardMapper;
import com.pbcs.cardservice.card.repository.CardRepository;

import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;

import com.pbcs.cardservice.otp.enums.OtpPurpose;
import com.pbcs.cardservice.otp.enums.OtpVerificationResult;

import com.pbcs.cardservice.otp.service.ActivationOtpDelivery;
import com.pbcs.cardservice.otp.service.DeactivationOtpDelivery;
import com.pbcs.cardservice.otp.service.CardDetailsOtpDelivery;
import com.pbcs.cardservice.otp.service.CardUnblockOtpDelivery;
import com.pbcs.cardservice.otp.service.OtpCryptoService;
import com.pbcs.cardservice.otp.service.OtpRedisService;
import com.pbcs.cardservice.otp.service.OtpVerificationService;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class CardLifecycleService {

    private static final int OTP_EXPIRY_SECONDS = 300;

    private final CardRepository cardRepository;

    private final OtpCryptoService otpCryptoService;

    private final OtpRedisService otpRedisService;

    private final OtpVerificationService otpVerificationService;

    private final ObjectProvider<ActivationOtpDelivery>
            activationDeliveryProvider;

    private final ObjectProvider<DeactivationOtpDelivery>
            deactivationDeliveryProvider;

    private final ObjectProvider<CardDetailsOtpDelivery>
            cardDetailsDeliveryProvider;

    private final ObjectProvider<CardUnblockOtpDelivery>
            unblockDeliveryProvider;

    private final CardMapper cardMapper;

    private final TransactionTemplate transactionTemplate;


    // ==========================================
    // CONSTRUCTOR
    // ==========================================

    public CardLifecycleService(
            CardRepository cardRepository,
            OtpCryptoService otpCryptoService,
            OtpRedisService otpRedisService,
            OtpVerificationService otpVerificationService,
            ObjectProvider<ActivationOtpDelivery>
                    activationDeliveryProvider,
            ObjectProvider<DeactivationOtpDelivery>
                    deactivationDeliveryProvider,
            ObjectProvider<CardDetailsOtpDelivery>
                    cardDetailsDeliveryProvider,
            ObjectProvider<CardUnblockOtpDelivery>
                    unblockDeliveryProvider,
            CardMapper cardMapper,
            PlatformTransactionManager transactionManager) {

        this.cardRepository = cardRepository;

        this.otpCryptoService = otpCryptoService;

        this.otpRedisService = otpRedisService;

        this.otpVerificationService = otpVerificationService;

        this.activationDeliveryProvider =
                activationDeliveryProvider;

        this.deactivationDeliveryProvider =
                deactivationDeliveryProvider;

        this.cardDetailsDeliveryProvider =
                cardDetailsDeliveryProvider;

        this.unblockDeliveryProvider =
                unblockDeliveryProvider;

        this.cardMapper = cardMapper;

        this.transactionTemplate =
                new TransactionTemplate(transactionManager);
    }


    // ==========================================
    // REQUEST OTP
    // ==========================================

    public ActivationOtpResponse requestOtp(
            String ownerUserId,
            UUID cardReference,
            OtpPurpose purpose) {

        validateRequest(ownerUserId, cardReference);

        validatePurpose(purpose);

        ensureNoExistingTransaction();

        OtpSender sender = resolveSender(purpose);

        String otp = otpCryptoService.generateOtp();

        UUID challengeId =
                otpCryptoService.generateChallengeId();

        String otpMac = otpCryptoService.generateMac(
                ownerUserId,
                cardReference,
                purpose,
                challengeId,
                otp
        );


        transactionTemplate.executeWithoutResult(status -> {

            Card card = findCardForUpdate(
                    ownerUserId,
                    cardReference
            );

            LocalDateTime now =
                    LocalDateTime.now(ZoneOffset.UTC);

            validateEligibility(card, purpose, now);

            otpRedisService.storeChallenge(
                    ownerUserId,
                    cardReference,
                    purpose,
                    challengeId,
                    otpMac
            );
        });


        // Send OTP outside the database transaction

        try {

            sender.send(
                    ownerUserId,
                    cardReference,
                    otp
            );

        } catch (RuntimeException ex) {

            log.warn(
                    "Card lifecycle OTP delivery failed. "
                    + "Purpose: {}, Error: {}",
                    purpose,
                    ex.getClass().getSimpleName()
            );

            throw new BusinessException(
                    ErrorCode.OTP_SERVICE_UNAVAILABLE
            );
        }


        return new ActivationOtpResponse(
                challengeId,
                OTP_EXPIRY_SECONDS
        );
    }


    // ==========================================
    // VERIFY OTP FOR ACTIVATION,
    // DEACTIVATION AND UNBLOCKING
    // ==========================================

    public CardSummaryResponse verifyAndExecute(
            String ownerUserId,
            UUID cardReference,
            OtpPurpose purpose,
            UUID challengeId,
            String otp) {

        if (purpose != OtpPurpose.CARD_ACTIVATION
                && purpose != OtpPurpose.CARD_DEACTIVATION
                && purpose != OtpPurpose.CARD_UNBLOCK) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }

        return verifyAndExecuteInternal(
                ownerUserId,
                cardReference,
                purpose,
                challengeId,
                otp,
                card -> new CardSummaryResponse(
                        card.getCardReference(),
                        card.getStatus()
                )
        );
    }


    // ==========================================
    // VERIFY OTP AND RETURN MASKED CARD DETAILS
    // ==========================================

    public CardResponse verifyAndGetCardDetails(
            String ownerUserId,
            UUID cardReference,
            UUID challengeId,
            String otp) {

        return verifyAndExecuteInternal(
                ownerUserId,
                cardReference,
                OtpPurpose.CARD_DETAILS,
                challengeId,
                otp,
                cardMapper::toResponse
        );
    }


    // ==========================================
    // COMMON GENERIC OTP VERIFICATION
    // ==========================================

    private <T> T verifyAndExecuteInternal(
            String ownerUserId,
            UUID cardReference,
            OtpPurpose purpose,
            UUID challengeId,
            String otp,
            Function<Card, T> responseMapper) {

        validateRequest(ownerUserId, cardReference);

        validatePurpose(purpose);

        ensureNoExistingTransaction();

        if (challengeId == null
                || otp == null
                || !otp.matches("[0-9]{6}")) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }


        LifecycleOutcome<T> outcome =
                transactionTemplate.execute(status -> {

            // Acquire pessimistic database lock

            Card card = findCardForUpdate(
                    ownerUserId,
                    cardReference
            );

            LocalDateTime now =
                    LocalDateTime.now(ZoneOffset.UTC);

            validateEligibility(card, purpose, now);


            // Verify OTP atomically using Redis

            OtpVerificationResult result =
                    otpVerificationService.verifyOtp(
                            ownerUserId,
                            cardReference,
                            purpose,
                            challengeId,
                            otp
                    );


            LocalDateTime verifiedAt =
                    LocalDateTime.now(ZoneOffset.UTC);


            return switch (result) {

                case VERIFIED -> {

                    executeOperation(
                            card,
                            purpose,
                            verifiedAt
                    );

                    T response =
                            responseMapper.apply(card);

                    yield new LifecycleOutcome<T>(
                            response,
                            null
                    );
                }


                case INVALID_OTP -> {

                    card.recordFailedOtpAttempt(
                            verifiedAt
                    );

                    ErrorCode error =
                            card.isOtpLocked(verifiedAt)

                            ? ErrorCode.OTP_VERIFICATION_LOCKED

                            : ErrorCode.INVALID_OTP;

                    yield new LifecycleOutcome<T>(
                            null,
                            error
                    );
                }


                case LOCKED_NOW, LOCKED -> {

                    card.applyOtpSecurityLock(
                            verifiedAt
                    );

                    yield new LifecycleOutcome<T>(
                            null,
                            ErrorCode.OTP_VERIFICATION_LOCKED
                    );
                }


                case CHALLENGE_NOT_FOUND,
                     CONTEXT_MISMATCH ->

                    new LifecycleOutcome<T>(
                            null,
                            ErrorCode.OTP_CHALLENGE_INVALID
                    );
            };
        });


        // Database transaction has committed

        if (outcome == null) {

            throw new BusinessException(
                    ErrorCode.INTERNAL_SERVER_ERROR
            );
        }


        // Throw business exception only after commit.
        // This prevents failed OTP attempts from
        // being rolled back.

        if (outcome.error() != null) {

            throw new BusinessException(
                    outcome.error()
            );
        }


        return outcome.response();
    }


    // ==========================================
    // EXECUTE CARD LIFECYCLE OPERATION
    // ==========================================

    private void executeOperation(
            Card card,
            OtpPurpose purpose,
            LocalDateTime now) {

        switch (purpose) {

            case CARD_ACTIVATION ->

                card.activateWithOtp(now);


            case CARD_DEACTIVATION ->

                card.deactivateWithOtp(now);


            case CARD_DETAILS -> {

                card.validateActiveCard(
                        now.toLocalDate()
                );

                card.resetOtpFailures(now);
            }


            case CARD_UNBLOCK ->

                card.unblockWithOtp(now);


            default -> throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }
    }


    // ==========================================
    // VALIDATE CARD ELIGIBILITY
    // ==========================================

    private void validateEligibility(
            Card card,
            OtpPurpose purpose,
            LocalDateTime now) {

        card.validateOtpNotLocked(now);

        switch (purpose) {

            case CARD_ACTIVATION -> {

                if (card.getStatus()
                        != CardStatus.PENDING_ACTIVATION

                        && card.getStatus()
                        != CardStatus.INACTIVE) {

                    throw new BusinessException(
                            ErrorCode.INVALID_CARD_STATUS
                    );
                }

                if (card.isExpired(now.toLocalDate())) {

                    throw new BusinessException(
                            ErrorCode.CARD_EXPIRED
                    );
                }
            }


            case CARD_DEACTIVATION -> {

                if (card.getStatus()
                        != CardStatus.ACTIVE) {

                    throw new BusinessException(
                            ErrorCode.INVALID_CARD_STATUS
                    );
                }
            }


            case CARD_DETAILS -> {

                card.validateActiveCard(
                        now.toLocalDate()
                );
            }


            case CARD_UNBLOCK -> {

                card.validateUnblockEligibility(now);
            }


            default -> throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }
    }


    // ==========================================
    // RESOLVE OTP DELIVERY PROVIDER
    // ==========================================

    private OtpSender resolveSender(OtpPurpose purpose) {

        return switch (purpose) {

            case CARD_ACTIVATION -> {

                ActivationOtpDelivery delivery =
                        activationDeliveryProvider
                                .getIfAvailable();

                if (delivery == null) {

                    throw new BusinessException(
                            ErrorCode.OTP_SERVICE_UNAVAILABLE
                    );
                }

                yield delivery::send;
            }


            case CARD_DEACTIVATION -> {

                DeactivationOtpDelivery delivery =
                        deactivationDeliveryProvider
                                .getIfAvailable();

                if (delivery == null) {

                    throw new BusinessException(
                            ErrorCode.OTP_SERVICE_UNAVAILABLE
                    );
                }

                yield delivery::send;
            }


            case CARD_DETAILS -> {

                CardDetailsOtpDelivery delivery =
                        cardDetailsDeliveryProvider
                                .getIfAvailable();

                if (delivery == null) {

                    throw new BusinessException(
                            ErrorCode.OTP_SERVICE_UNAVAILABLE
                    );
                }

                yield delivery::send;
            }


            case CARD_UNBLOCK -> {

                CardUnblockOtpDelivery delivery =
                        unblockDeliveryProvider
                                .getIfAvailable();

                if (delivery == null) {

                    throw new BusinessException(
                            ErrorCode.OTP_SERVICE_UNAVAILABLE
                    );
                }

                yield delivery::send;
            }


            default -> throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        };
    }


    // ==========================================
    // FIND CARD AND ACQUIRE DATABASE LOCK
    // ==========================================

    private Card findCardForUpdate(
            String ownerUserId,
            UUID cardReference) {

        return cardRepository.findCardForUpdate(
                cardReference.toString(),
                ownerUserId
        ).orElseThrow(() ->

                new BusinessException(
                        ErrorCode.CARD_NOT_FOUND
                )
        );
    }


    // ==========================================
    // INPUT VALIDATION
    // ==========================================

    private void validateRequest(
            String ownerUserId,
            UUID cardReference) {

        if (ownerUserId == null
                || ownerUserId.isBlank()
                || ownerUserId.length() > 128
                || cardReference == null) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }
    }


    // ==========================================
    // VALIDATE OTP PURPOSE
    // ==========================================

    private void validatePurpose(OtpPurpose purpose) {

        if (purpose != OtpPurpose.CARD_ACTIVATION
                && purpose != OtpPurpose.CARD_DEACTIVATION
                && purpose != OtpPurpose.CARD_DETAILS
                && purpose != OtpPurpose.CARD_UNBLOCK) {

            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED
            );
        }
    }


    // ==========================================
    // PREVENT ACCIDENTAL OUTER TRANSACTION
    // ==========================================

    private void ensureNoExistingTransaction() {

        if (TransactionSynchronizationManager
                    .isActualTransactionActive()

                || TransactionSynchronizationManager
                    .isSynchronizationActive()) {

            throw new IllegalStateException(
                    "Card lifecycle operations must not "
                    + "run inside an existing transaction"
            );
        }
    }


    // ==========================================
    // FUNCTIONAL INTERFACE FOR OTP DELIVERY
    // ==========================================

    @FunctionalInterface
    private interface OtpSender {

        void send(
                String ownerUserId,
                UUID cardReference,
                String otp
        );
    }


    // ==========================================
    // GENERIC TRANSACTION RESULT
    // ==========================================

    private record LifecycleOutcome<T>(

            T response,

            ErrorCode error

    ) {
    }
}
