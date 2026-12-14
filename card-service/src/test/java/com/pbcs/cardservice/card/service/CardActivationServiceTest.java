package com.pbcs.cardservice.card.service;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import com.pbcs.cardservice.card.dto.ActivationOtpResponse;
import com.pbcs.cardservice.card.entity.Card;
import com.pbcs.cardservice.card.enums.CardStatus;
import com.pbcs.cardservice.card.repository.CardRepository;
import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.otp.service.ActivationOtpDelivery;
import com.pbcs.cardservice.otp.util.OtpRedisKeys;
import com.pbcs.cardservice.otp.enums.OtpPurpose;
import com.pbcs.cardservice.otp.service.DeactivationOtpDelivery;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import com.pbcs.cardservice.transaction.dto.CardTransactionRequest;
import com.pbcs.cardservice.transaction.service.CardTransactionService;
import com.pbcs.cardservice.otp.service.CardDetailsOtpDelivery;
import com.pbcs.cardservice.otp.service.CardUnblockOtpDelivery;

@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
class CardActivationServiceTest {
    @Autowired
    private CardTransactionService transactionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @MockitoBean
    private CardDetailsOtpDelivery cardDetailsOtpDelivery;
    @MockitoBean
    private CardUnblockOtpDelivery unblockOtpDelivery;

    @Autowired
    private CardLifecycleService lifecycleService;
    @MockitoBean
    private DeactivationOtpDelivery deactivationOtpDelivery;
    // ==========================================
    // MYSQL TESTCONTAINER
    // ==========================================
    @Container
    static final MySQLContainer mysql =
            new MySQLContainer("mysql:8.4")
                    .withDatabaseName("pbcs_test_db")
                    .withUsername("test")
                    .withPassword("test");
    // ==========================================
    // REDIS TESTCONTAINER
    // ==========================================
    @Container
    static final GenericContainer<?> redis =
            new GenericContainer<>(
                    DockerImageName.parse("redis:8-alpine")
            ).withExposedPorts(6379);
    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry) {
        registry.add(
                "spring.datasource.url",
                mysql::getJdbcUrl
        );
        registry.add(
                "spring.datasource.username",
                mysql::getUsername
        );
        registry.add(
                "spring.datasource.password",
                mysql::getPassword
        );
        registry.add(
                "spring.flyway.url",
                mysql::getJdbcUrl
        );
        registry.add(
                "spring.flyway.user",
                mysql::getUsername
        );
        registry.add(
                "spring.flyway.password",
                mysql::getPassword
        );
        registry.add(
                "spring.data.redis.host",
                redis::getHost
        );
        registry.add(
                "spring.data.redis.port",
                () -> redis.getMappedPort(6379)
        );
    }
    @Autowired
    private CardRepository cardRepository;
    @Autowired
    private CardActivationService activationService;
    @Autowired
    private StringRedisTemplate redisTemplate;
    @MockitoBean
    private ActivationOtpDelivery otpDelivery;
    private String ownerUserId;
    private UUID cardReference;
    // ==========================================
    // CREATE FRESH TEST CARD
    // ==========================================
    @BeforeEach
    void setUp() {
        ownerUserId = UUID.randomUUID().toString();
        Card card = Card.create(
                ownerUserId,
                "Test Customer",
                "1234",
                LocalDate.now(ZoneOffset.UTC)
                        .plusYears(3)
        );
        card = cardRepository.save(card);
        cardReference = UUID.fromString(
                card.getCardReference()
        );
    }
    // ==========================================
    // TEST 1: REQUEST ACTIVATION OTP
    // ==========================================
    @Test
    void shouldRequestActivationOtp() {
        IssuedOtp issued = requestOtp();
        assertThat(issued.response().challengeId())
                .isNotNull();
        assertThat(issued.response().expiresInSeconds())
                .isEqualTo(300);
        assertThat(issued.otp())
                .matches("[0-9]{6}");
        assertThat(
                redisTemplate.hasKey(
                    OtpRedisKeys.challenge(cardReference)
                )
        ).isTrue();
        assertThat(findCard().getStatus())
                .isEqualTo(
                    CardStatus.PENDING_ACTIVATION
                );
    }
    // ==========================================
    // TEST 2: SUCCESSFUL ACTIVATION
    // ==========================================
    @Test
    void shouldActivateCardWithCorrectOtp() {
        IssuedOtp issued = requestOtp();
        var response = activationService.activateCard(
                ownerUserId,
                cardReference,
                issued.response().challengeId(),
                issued.otp()
        );
        assertThat(response.status())
                .isEqualTo(CardStatus.ACTIVE);
        Card updatedCard = findCard();
        assertThat(updatedCard.getStatus())
                .isEqualTo(CardStatus.ACTIVE);
        assertThat(updatedCard.getActivatedAt())
                .isNotNull();
        assertThat(updatedCard.getFailedOtpAttempts())
                .isZero();
        assertThat(updatedCard.getOtpLockedUntil())
                .isNull();
        assertThat(
                redisTemplate.hasKey(
                    OtpRedisKeys.challenge(cardReference)
                )
        ).isFalse();
    }
    // ==========================================
    // TEST 3: INCORRECT OTP MUST BE COMMITTED
    // ==========================================
    @Test
    void shouldPersistFailedAttemptDespiteException() {
        IssuedOtp issued = requestOtp();
        assertBusinessError(
                () -> activateWithWrongOtp(issued),
                ErrorCode.INVALID_OTP
        );
        // Read committed state from MySQL
        Card updatedCard = findCard();
        assertThat(updatedCard.getFailedOtpAttempts())
                .isEqualTo(1);
        assertThat(updatedCard.getStatus())
                .isEqualTo(
                    CardStatus.PENDING_ACTIVATION
                );
    }
    // ==========================================
    // TEST 4: DURABLE SECURITY LOCK
    // ==========================================
    @Test
    void shouldPersistLockAfterThreeWrongAttempts() {
        IssuedOtp issued = requestOtp();
        for (int i = 0; i < 2; i++) {
            assertBusinessError(
                    () -> activateWithWrongOtp(issued),
                    ErrorCode.INVALID_OTP
            );
        }
        assertBusinessError(
                () -> activateWithWrongOtp(issued),
                ErrorCode.OTP_VERIFICATION_LOCKED
        );
        Card updatedCard = findCard();
        assertThat(updatedCard.getFailedOtpAttempts())
                .isEqualTo(3);
        assertThat(updatedCard.getOtpLockedUntil())
                .isAfter(
                    LocalDateTime.now(ZoneOffset.UTC)
                            .plusHours(23)
                );
        // Pending card must not become active or blocked
        assertThat(updatedCard.getStatus())
                .isEqualTo(
                    CardStatus.PENDING_ACTIVATION
                );
        // Simulate loss of temporary Redis lock
        redisTemplate.delete(
                OtpRedisKeys.lock(cardReference)
        );
        // Durable MySQL lock must still prevent issuance
        assertBusinessError(
                () -> activationService.requestActivationOtp(
                        ownerUserId,
                        cardReference
                ),
                ErrorCode.OTP_VERIFICATION_LOCKED
        );
    }
    // ==========================================
    // TEST 5: REJECT ANOTHER CUSTOMER
    // ==========================================
    @Test
    void shouldRejectUnauthorizedCustomer() {
        IssuedOtp issued = requestOtp();
        assertBusinessError(
                () -> activationService.activateCard(
                        "another-user",
                        cardReference,
                        issued.response().challengeId(),
                        issued.otp()
                ),
                ErrorCode.CARD_NOT_FOUND
        );
        assertThat(findCard().getFailedOtpAttempts())
                .isZero();
        // OTP must remain available for its actual owner
        assertThat(
                redisTemplate.hasKey(
                    OtpRedisKeys.challenge(cardReference)
                )
        ).isTrue();
    }
    // ==========================================
    // TEST 6: EXPIRED OR MISSING CHALLENGE
    // ==========================================
    @Test
    void shouldRejectExpiredChallenge() {
        IssuedOtp issued = requestOtp();
        // Simulate expiration
        redisTemplate.delete(
                OtpRedisKeys.challenge(cardReference)
        );
        assertBusinessError(
                () -> activationService.activateCard(
                        ownerUserId,
                        cardReference,
                        issued.response().challengeId(),
                        issued.otp()
                ),
                ErrorCode.OTP_CHALLENGE_INVALID
        );
        assertThat(findCard().getStatus())
                .isEqualTo(
                    CardStatus.PENDING_ACTIVATION
                );
        assertThat(findCard().getFailedOtpAttempts())
                .isZero();
    }
    // ==========================================
    // TEST 7: PREVENT REPEATED ACTIVATION
    // ==========================================
    @Test
    void shouldRejectRepeatedActivation() {
        IssuedOtp issued = requestOtp();
        activationService.activateCard(
                ownerUserId,
                cardReference,
                issued.response().challengeId(),
                issued.otp()
        );
        assertBusinessError(
                () -> activationService.activateCard(
                        ownerUserId,
                        cardReference,
                        issued.response().challengeId(),
                        issued.otp()
                ),
                ErrorCode.INVALID_CARD_STATUS
        );
        assertThat(findCard().getStatus())
                .isEqualTo(CardStatus.ACTIVE);
    }
    // ==========================================
    // TEST 8: RESET FAILURES AFTER SUCCESS
    // ==========================================
    @Test
    void shouldResetFailedAttemptsAfterCorrectOtp() {
        IssuedOtp issued = requestOtp();
        assertBusinessError(
                () -> activateWithWrongOtp(issued),
                ErrorCode.INVALID_OTP
        );
        assertThat(findCard().getFailedOtpAttempts())
                .isEqualTo(1);
        activationService.activateCard(
                ownerUserId,
                cardReference,
                issued.response().challengeId(),
                issued.otp()
        );
        Card updatedCard = findCard();
        assertThat(updatedCard.getFailedOtpAttempts())
                .isZero();
        assertThat(updatedCard.getStatus())
                .isEqualTo(CardStatus.ACTIVE);
    }
    // ==========================================
    // HELPER: REQUEST AND CAPTURE OTP
    // ==========================================
    private IssuedOtp requestOtp() {
        ActivationOtpResponse response =
                activationService.requestActivationOtp(
                        ownerUserId,
                        cardReference
                );
        ArgumentCaptor<String> otpCaptor =
                ArgumentCaptor.forClass(String.class);
        verify(otpDelivery).send(
                eq(ownerUserId),
                eq(cardReference),
                otpCaptor.capture()
        );
        return new IssuedOtp(
                response,
                otpCaptor.getValue()
        );
    }
    // ==========================================
    // HELPER: SUBMIT INCORRECT OTP
    // ==========================================
    private void activateWithWrongOtp(IssuedOtp issued) {
        String wrongOtp =
                issued.otp().equals("000000")
                ? "111111"
                : "000000";
        activationService.activateCard(
                ownerUserId,
                cardReference,
                issued.response().challengeId(),
                wrongOtp
        );
    }
    // ==========================================
    // HELPER: READ CARD FROM DATABASE
    // ==========================================
    private Card findCard() {
        return cardRepository
                .findByCardReferenceAndOwnerUserId(
                        cardReference.toString(),
                        ownerUserId
                )
                .orElseThrow();
    }
    // ==========================================
    // HELPER: ASSERT BUSINESS EXCEPTION
    // ==========================================
    private void assertBusinessError(
            Runnable action,
            ErrorCode expectedError) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> assertThat(ex.getErrorCode())
                                .isEqualTo(expectedError)
                );
    }
    private record IssuedOtp(
            ActivationOtpResponse response,
            String otp
    ) {
    }
    private void prepareActiveCard() {
        IssuedOtp issued = requestOtp();
        activationService.activateCard(
                ownerUserId,
                cardReference,
                issued.response().challengeId(),
                issued.otp()
        );
        // Simulate completion of resend cooldown
        redisTemplate.delete(
                OtpRedisKeys.cooldown(cardReference)
        );
    }
    private IssuedOtp requestDeactivationOtp() {
        ActivationOtpResponse response =
                lifecycleService.requestOtp(
                        ownerUserId,
                        cardReference,
                        OtpPurpose.CARD_DEACTIVATION
                );
        ArgumentCaptor<String> captor =
                ArgumentCaptor.forClass(String.class);
        verify(deactivationOtpDelivery).send(
                eq(ownerUserId),
                eq(cardReference),
                captor.capture()
        );
        return new IssuedOtp(
                response,
                captor.getValue()
        );
    }
    @Test
    void shouldDeactivateActiveCardWithCorrectOtp() {
        prepareActiveCard();
        IssuedOtp issued = requestDeactivationOtp();
        var response = lifecycleService.verifyAndExecute(
                ownerUserId,
                cardReference,
                OtpPurpose.CARD_DEACTIVATION,
                issued.response().challengeId(),
                issued.otp()
        );
        assertThat(response.status())
                .isEqualTo(CardStatus.INACTIVE);
        Card card = findCard();
        assertThat(card.getStatus())
                .isEqualTo(CardStatus.INACTIVE);
        assertThat(card.getDeactivatedAt())
                .isNotNull();
        assertThat(card.getFailedOtpAttempts())
                .isZero();
    }
    @Test
    void shouldPersistFailedDeactivationAttempt() {
        prepareActiveCard();
        IssuedOtp issued = requestDeactivationOtp();
        String wrongOtp =
                issued.otp().equals("000000")
                ? "111111"
                : "000000";
        assertBusinessError(
                () -> lifecycleService.verifyAndExecute(
                        ownerUserId,
                        cardReference,
                        OtpPurpose.CARD_DEACTIVATION,
                        issued.response().challengeId(),
                        wrongOtp
                ),
                ErrorCode.INVALID_OTP
        );
        Card card = findCard();
        assertThat(card.getFailedOtpAttempts())
                .isEqualTo(1);
        assertThat(card.getStatus())
                .isEqualTo(CardStatus.ACTIVE);
    }
    @Test
    void shouldBlockActiveCardAfterThreeWrongOtps() {
        prepareActiveCard();
        IssuedOtp issued = requestDeactivationOtp();
        String wrongOtp =
                issued.otp().equals("000000")
                ? "111111"
                : "000000";
        for (int i = 0; i < 2; i++) {
            assertBusinessError(
                    () -> lifecycleService.verifyAndExecute(
                            ownerUserId,
                            cardReference,
                            OtpPurpose.CARD_DEACTIVATION,
                            issued.response().challengeId(),
                            wrongOtp
                    ),
                    ErrorCode.INVALID_OTP
            );
        }
        assertBusinessError(
                () -> lifecycleService.verifyAndExecute(
                        ownerUserId,
                        cardReference,
                        OtpPurpose.CARD_DEACTIVATION,
                        issued.response().challengeId(),
                        wrongOtp
                ),
                ErrorCode.OTP_VERIFICATION_LOCKED
        );
        Card card = findCard();
        assertThat(card.getStatus())
                .isEqualTo(CardStatus.BLOCKED);
        assertThat(card.getFailedOtpAttempts())
                .isEqualTo(3);
        assertThat(card.getBlockedAt())
                .isNotNull();
        assertThat(card.getOtpLockedUntil())
                .isAfter(
                    LocalDateTime.now(ZoneOffset.UTC)
                            .plusHours(23)
                );
    }
    @Test
    void shouldRejectDeactivationOfPendingCard() {
        assertBusinessError(
                () -> lifecycleService.requestOtp(
                        ownerUserId,
                        cardReference,
                        OtpPurpose.CARD_DEACTIVATION
                ),
                ErrorCode.INVALID_CARD_STATUS
        );
        verifyNoInteractions(deactivationOtpDelivery);
    }
    @Test
    void shouldRejectActivationOtpForDeactivation() {
        IssuedOtp activationOtp = requestOtp();
        activationService.activateCard(
                ownerUserId,
                cardReference,
                activationOtp.response().challengeId(),
                activationOtp.otp()
        );
        redisTemplate.delete(
                OtpRedisKeys.cooldown(cardReference)
        );
        IssuedOtp deactivationOtp =
                requestDeactivationOtp();
        assertBusinessError(
                () -> lifecycleService.verifyAndExecute(
                        ownerUserId,
                        cardReference,
                        OtpPurpose.CARD_DEACTIVATION,
                        activationOtp.response().challengeId(),
                        activationOtp.otp()
                ),
                ErrorCode.OTP_CHALLENGE_INVALID
        );
        assertThat(findCard().getStatus())
                .isEqualTo(CardStatus.ACTIVE);
        // Actual deactivation challenge remains valid
        lifecycleService.verifyAndExecute(
                ownerUserId,
                cardReference,
                OtpPurpose.CARD_DEACTIVATION,
                deactivationOtp.response().challengeId(),
                deactivationOtp.otp()
        );
        assertThat(findCard().getStatus())
                .isEqualTo(CardStatus.INACTIVE);
    }

    // STEP 36: SECURE CARD DETAILS

    @Test
    void shouldReturnCardDetailsWithCorrectOtp() {
        prepareActiveCard();
        IssuedOtp issued = requestCardDetailsOtp();
        var response = lifecycleService.verifyAndGetCardDetails(
                ownerUserId, cardReference, issued.response().challengeId(), issued.otp());
        assertThat(response.cardReference()).isEqualTo(cardReference.toString());
        assertThat(response.maskedCardNumber()).contains("*").endsWith("1234");
        assertThat(response.status()).isEqualTo(CardStatus.ACTIVE);
        assertThat(response.balance()).isEqualByComparingTo("0.00");
        assertThat(response.currency()).isEqualTo("INR");
        assertThat(redisTemplate.hasKey(OtpRedisKeys.challenge(cardReference))).isFalse();
    }

    @Test
    void shouldRejectCardDetailsWithIncorrectOtp() {
        prepareActiveCard();
        IssuedOtp issued = requestCardDetailsOtp();
        assertBusinessError(() -> verifyDetails(issued, getWrongOtp(issued)), ErrorCode.INVALID_OTP);
        assertThat(findCard().getFailedOtpAttempts()).isEqualTo(1);
    }

    @Test
    void shouldRejectReusedCardDetailsOtp() {
        prepareActiveCard();
        IssuedOtp issued = requestCardDetailsOtp();
        verifyDetails(issued, issued.otp());
        assertBusinessError(() -> verifyDetails(issued, issued.otp()), ErrorCode.OTP_CHALLENGE_INVALID);
    }

    @Test
    void shouldRejectCardDetailsForAnotherCustomer() {
        prepareActiveCard();
        IssuedOtp issued = requestCardDetailsOtp();
        assertBusinessError(() -> lifecycleService.verifyAndGetCardDetails(
                "another-user", cardReference, issued.response().challengeId(), issued.otp()),
                ErrorCode.CARD_NOT_FOUND);
        assertThat(findCard().getFailedOtpAttempts()).isZero();
        assertThat(redisTemplate.hasKey(OtpRedisKeys.challenge(cardReference))).isTrue();
    }

    @Test
    void shouldRejectDetailsForPendingCard() {
        assertBusinessError(() -> lifecycleService.requestOtp(
                ownerUserId, cardReference, OtpPurpose.CARD_DETAILS), ErrorCode.CARD_NOT_ACTIVE);
        verifyNoInteractions(cardDetailsOtpDelivery);
    }

    // STEP 37: DURABLE CARD BLOCKING

    @Test
    void shouldRejectReloadForBlockedCard() {
        blockActiveCard();
        BigDecimal balanceBefore = findCard().getBalance();
        assertBusinessError(() -> transactionService.reloadCard(
                ownerUserId, cardReference.toString(), UUID.randomUUID().toString(),
                new CardTransactionRequest(new BigDecimal("1000.00"), "Blocked reload")),
                ErrorCode.CARD_NOT_ACTIVE);
        assertThat(findCard().getBalance()).isEqualByComparingTo(balanceBefore);
    }

    @Test
    void shouldRejectDebitForBlockedCard() {
        prepareActiveCard();
        transactionService.reloadCard(ownerUserId, cardReference.toString(), UUID.randomUUID().toString(),
                new CardTransactionRequest(new BigDecimal("1000.00"), "Fund test card"));
        blockPreparedActiveCard();
        BigDecimal balanceBefore = findCard().getBalance();
        assertBusinessError(() -> transactionService.debitCard(
                ownerUserId, cardReference.toString(), UUID.randomUUID().toString(),
                new CardTransactionRequest(new BigDecimal("100.00"), "Blocked debit")),
                ErrorCode.CARD_NOT_ACTIVE);
        assertThat(findCard().getBalance()).isEqualByComparingTo(balanceBefore);
    }

    @Test
    void shouldPreserveBlockedStatusAfterRedisDataLoss() {
        blockActiveCard();
        deleteOtpKeys();
        assertThat(redisTemplate.hasKey(OtpRedisKeys.lock(cardReference))).isFalse();
        Card card = findCard();
        assertThat(card.getStatus()).isEqualTo(CardStatus.BLOCKED);
        assertThat(card.getFailedOtpAttempts()).isEqualTo(3);
        assertThat(card.getOtpLockedUntil()).isAfter(LocalDateTime.now(ZoneOffset.UTC));
        assertBusinessError(() -> lifecycleService.requestOtp(ownerUserId, cardReference,
                OtpPurpose.CARD_DETAILS), ErrorCode.OTP_VERIFICATION_LOCKED);
    }

    @Test
    void shouldPreserveFailedAttemptsAfterRedisCounterLoss() {
        prepareActiveCard();
        IssuedOtp issued = requestCardDetailsOtp();
        String wrongOtp = getWrongOtp(issued);
        assertBusinessError(() -> verifyDetails(issued, wrongOtp), ErrorCode.INVALID_OTP);
        assertThat(findCard().getFailedOtpAttempts()).isEqualTo(1);
        redisTemplate.delete(OtpRedisKeys.failedAttempts(cardReference));
        assertBusinessError(() -> verifyDetails(issued, wrongOtp), ErrorCode.INVALID_OTP);
        assertThat(findCard().getFailedOtpAttempts()).isEqualTo(2);
        assertBusinessError(() -> verifyDetails(issued, wrongOtp), ErrorCode.OTP_VERIFICATION_LOCKED);
        assertThat(findCard().getFailedOtpAttempts()).isEqualTo(3);
        assertThat(findCard().getStatus()).isEqualTo(CardStatus.BLOCKED);
    }

    @Test
    void shouldHandleConcurrentFailedOtpAttempts() throws Exception {
        prepareActiveCard();
        IssuedOtp issued = requestCardDetailsOtp();
        String wrongOtp = getWrongOtp(issued);
        var executor = Executors.newFixedThreadPool(3);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<ErrorCode> task = () -> {
                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("Start latch timed out");
                }
                try {
                    verifyDetails(issued, wrongOtp);
                    throw new AssertionError("Incorrect OTP must not succeed");
                } catch (BusinessException ex) {
                    return ex.getErrorCode();
                }
            };
            var first = executor.submit(task);
            var second = executor.submit(task);
            var third = executor.submit(task);
            start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS),
                    third.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(
                    ErrorCode.INVALID_OTP, ErrorCode.INVALID_OTP, ErrorCode.OTP_VERIFICATION_LOCKED);
            assertThat(findCard().getFailedOtpAttempts()).isEqualTo(3);
            assertThat(findCard().getStatus()).isEqualTo(CardStatus.BLOCKED);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void shouldRemainBlockedAfterCooldownCompletes() {
        blockActiveCard();
        completeRecoveryCooldown();
        Card card = findCard();
        assertThat(card.isOtpLocked(LocalDateTime.now(ZoneOffset.UTC))).isFalse();
        assertThat(card.getStatus()).isEqualTo(CardStatus.BLOCKED);
        assertBusinessError(() -> activationService.requestActivationOtp(ownerUserId, cardReference),
                ErrorCode.INVALID_CARD_STATUS);
        assertBusinessError(() -> transactionService.reloadCard(ownerUserId, cardReference.toString(),
                UUID.randomUUID().toString(), new CardTransactionRequest(new BigDecimal("100.00"),
                        "Cooldown completed")), ErrorCode.CARD_NOT_ACTIVE);
    }

    // STEP 38: CARD RECOVERY

    @Test
    void shouldRejectUnblockBeforeCooldown() {
        blockActiveCard();
        assertBusinessError(() -> lifecycleService.requestOtp(ownerUserId, cardReference,
                OtpPurpose.CARD_UNBLOCK), ErrorCode.OTP_VERIFICATION_LOCKED);
        verifyNoInteractions(unblockOtpDelivery);
    }

    @Test
    void shouldUnblockCardWithCorrectOtp() {
        blockActiveCard();
        completeRecoveryCooldown();
        IssuedOtp issued = requestUnblockOtp();
        var response = lifecycleService.verifyAndExecute(ownerUserId, cardReference,
                OtpPurpose.CARD_UNBLOCK, issued.response().challengeId(), issued.otp());
        assertThat(response.status()).isEqualTo(CardStatus.ACTIVE);
        Card card = findCard();
        assertThat(card.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card.getFailedOtpAttempts()).isZero();
        assertThat(card.getBlockedAt()).isNull();
        assertThat(card.getOtpLockedUntil()).isNull();
        assertThat(card.getActivatedAt()).isNotNull();
    }

    @Test
    void shouldRelockAfterThreeIncorrectRecoveryOtps() {
        blockActiveCard();
        completeRecoveryCooldown();
        IssuedOtp issued = requestUnblockOtp();
        String wrongOtp = getWrongOtp(issued);
        for (int i = 0; i < 2; i++) {
            assertBusinessError(() -> lifecycleService.verifyAndExecute(ownerUserId, cardReference,
                    OtpPurpose.CARD_UNBLOCK, issued.response().challengeId(), wrongOtp), ErrorCode.INVALID_OTP);
        }
        assertBusinessError(() -> lifecycleService.verifyAndExecute(ownerUserId, cardReference,
                OtpPurpose.CARD_UNBLOCK, issued.response().challengeId(), wrongOtp),
                ErrorCode.OTP_VERIFICATION_LOCKED);
        Card card = findCard();
        assertThat(card.getStatus()).isEqualTo(CardStatus.BLOCKED);
        assertThat(card.getFailedOtpAttempts()).isEqualTo(3);
        assertThat(card.getOtpLockedUntil()).isAfter(LocalDateTime.now(ZoneOffset.UTC).plusHours(23));
    }

    @Test
    void shouldRejectUnblockForExpiredCard() {
        blockActiveCard();
        completeRecoveryCooldown();
        jdbcTemplate.update("UPDATE cards SET expiry_date = ? WHERE card_reference = ?",
                LocalDate.now(ZoneOffset.UTC).minusDays(1), cardReference.toString());
        assertBusinessError(() -> lifecycleService.requestOtp(ownerUserId, cardReference,
                OtpPurpose.CARD_UNBLOCK), ErrorCode.CARD_EXPIRED);
        verifyNoInteractions(unblockOtpDelivery);
    }

    @Test
    void shouldRejectUnauthorizedCardRecovery() {
        blockActiveCard();
        completeRecoveryCooldown();
        IssuedOtp issued = requestUnblockOtp();
        assertBusinessError(() -> lifecycleService.verifyAndExecute("another-user", cardReference,
                OtpPurpose.CARD_UNBLOCK, issued.response().challengeId(), issued.otp()), ErrorCode.CARD_NOT_FOUND);
        assertThat(findCard().getStatus()).isEqualTo(CardStatus.BLOCKED);
        assertThat(redisTemplate.hasKey(OtpRedisKeys.challenge(cardReference))).isTrue();
    }

    @Test
    void shouldAllowReloadAfterSuccessfulRecovery() {
        blockActiveCard();
        completeRecoveryCooldown();
        IssuedOtp issued = requestUnblockOtp();
        lifecycleService.verifyAndExecute(ownerUserId, cardReference, OtpPurpose.CARD_UNBLOCK,
                issued.response().challengeId(), issued.otp());
        BigDecimal balanceBefore = findCard().getBalance();
        transactionService.reloadCard(ownerUserId, cardReference.toString(), UUID.randomUUID().toString(),
                new CardTransactionRequest(new BigDecimal("1000.00"), "Reload after recovery"));
        assertThat(findCard().getBalance()).isEqualByComparingTo(balanceBefore.add(new BigDecimal("1000.00")));
    }

    // HELPERS FOR STEPS 36-38

    private IssuedOtp requestCardDetailsOtp() {
        ActivationOtpResponse response = lifecycleService.requestOtp(ownerUserId, cardReference,
                OtpPurpose.CARD_DETAILS);
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(cardDetailsOtpDelivery).send(eq(ownerUserId), eq(cardReference), captor.capture());
        return new IssuedOtp(response, captor.getValue());
    }

    private void verifyDetails(IssuedOtp issued, String otp) {
        lifecycleService.verifyAndGetCardDetails(ownerUserId, cardReference,
                issued.response().challengeId(), otp);
    }

    private String getWrongOtp(IssuedOtp issued) {
        return issued.otp().equals("000000") ? "111111" : "000000";
    }

    private void blockActiveCard() {
        prepareActiveCard();
        blockPreparedActiveCard();
    }

    private void blockPreparedActiveCard() {
        IssuedOtp issued = requestCardDetailsOtp();
        String wrongOtp = getWrongOtp(issued);
        for (int i = 0; i < 2; i++) {
            assertBusinessError(() -> verifyDetails(issued, wrongOtp), ErrorCode.INVALID_OTP);
        }
        assertBusinessError(() -> verifyDetails(issued, wrongOtp), ErrorCode.OTP_VERIFICATION_LOCKED);
        assertThat(findCard().getStatus()).isEqualTo(CardStatus.BLOCKED);
    }

    private void deleteOtpKeys() {
        redisTemplate.delete(List.of(OtpRedisKeys.challenge(cardReference), OtpRedisKeys.cooldown(cardReference),
                OtpRedisKeys.sendCount(cardReference), OtpRedisKeys.failedAttempts(cardReference),
                OtpRedisKeys.lock(cardReference)));
    }

    private void completeRecoveryCooldown() {

        int updatedRows = jdbcTemplate.update(
                """
                UPDATE cards
                SET blocked_at = DATE_SUB(
                        UTC_TIMESTAMP(6), INTERVAL 72 HOUR
                    ),
                    otp_locked_until = DATE_SUB(
                        UTC_TIMESTAMP(6), INTERVAL 48 HOUR
                    )
                WHERE card_reference = ?
                """,
                cardReference.toString()
        );

        assertThat(updatedRows).isEqualTo(1);

        deleteOtpKeys();

        Card card = findCard();

        assertThat(card.getOtpLockedUntil())
                .isBefore(LocalDateTime.now(ZoneOffset.UTC));

        assertThat(card.isOtpLocked(
                LocalDateTime.now(ZoneOffset.UTC)
        )).isFalse();

        assertThat(card.getStatus())
                .isEqualTo(CardStatus.BLOCKED);
    }

    private IssuedOtp requestUnblockOtp() {
        ActivationOtpResponse response = lifecycleService.requestOtp(ownerUserId, cardReference,
                OtpPurpose.CARD_UNBLOCK);
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(unblockOtpDelivery).send(eq(ownerUserId), eq(cardReference), captor.capture());
        return new IssuedOtp(response, captor.getValue());
    }
}
