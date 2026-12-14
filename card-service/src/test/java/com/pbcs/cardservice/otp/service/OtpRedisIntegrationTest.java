
package com.pbcs.cardservice.otp.service;

import static org.assertj.core.api.Assertions.*;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.otp.enums.OtpPurpose;
import com.pbcs.cardservice.otp.enums.OtpVerificationResult;
import com.pbcs.cardservice.otp.util.OtpRedisKeys;

@Testcontainers
public class OtpRedisIntegrationTest {

    @Container
    static final GenericContainer<?> redis =
            new GenericContainer<>(
                    DockerImageName.parse("redis:8-alpine")
            ).withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;

    private static StringRedisTemplate redisTemplate;

    private static OtpCryptoService cryptoService;

    private static OtpRedisService redisService;

    private static OtpVerificationService verificationService;

    private String ownerUserId;

    private UUID cardReference;

    private UUID challengeId;

    private static final String CORRECT_OTP = "123456";

    private static final String WRONG_OTP = "999999";

    private static final OtpPurpose PURPOSE =
            OtpPurpose.CARD_ACTIVATION;


    // ==========================================
    // INITIALIZE REDIS AND SERVICES
    // ==========================================

    @BeforeAll
    static void initialize() {

        connectionFactory = new LettuceConnectionFactory(
                redis.getHost(),
                redis.getMappedPort(6379)
        );

        connectionFactory.afterPropertiesSet();

        connectionFactory.start();

        redisTemplate =
                new StringRedisTemplate(connectionFactory);

        cryptoService = new OtpCryptoService(
                Base64.getEncoder()
                        .encodeToString(new byte[32])
        );

        redisService =
                new OtpRedisService(redisTemplate);

        verificationService =
                new OtpVerificationService(
                        redisTemplate,
                        cryptoService
                );
    }


    // ==========================================
    // CLEAN UP REDIS CONNECTION
    // ==========================================

    @AfterAll
    static void cleanup() {

        if (connectionFactory != null) {

            connectionFactory.destroy();
        }
    }


    // ==========================================
    // CREATE TEST DATA
    // ==========================================

    @BeforeEach
    void setUp() {

        ownerUserId = UUID.randomUUID().toString();

        cardReference = UUID.randomUUID();

        challengeId = UUID.randomUUID();
    }


    // ==========================================
    // TEST 1: OTP STORAGE AND TTL
    // ==========================================

    @Test
    void shouldStoreProtectedOtpWithTTL() {

        issueOtp();

        String key =
                OtpRedisKeys.challenge(cardReference);

        Object storedMac =
                redisTemplate.opsForHash()
                        .get(key, "otpMac");

        assertThat(storedMac)
                .isEqualTo(
                    cryptoService.generateMac(
                            ownerUserId,
                            cardReference,
                            PURPOSE,
                            challengeId,
                            CORRECT_OTP
                    )
                );

        // Verify plaintext OTP is not stored

        assertThat(
                redisTemplate.opsForHash()
                        .hasKey(key, "otp")
        ).isFalse();

        // Verify five-minute TTL

        assertThat(
                redisTemplate.getExpire(
                        key,
                        TimeUnit.SECONDS
                )
        ).isBetween(290L, 300L);
    }


    // ==========================================
    // TEST 2: RESEND COOLDOWN
    // ==========================================

    @Test
    void shouldRejectImmediateResend() {

        issueOtp();

        assertThatThrownBy(this::issueOtp)
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> assertThat(ex.getErrorCode())
                            .isEqualTo(
                                ErrorCode.OTP_RESEND_COOLDOWN
                            )
                );
    }


    // ==========================================
    // TEST 3: MAXIMUM OTP SEND LIMIT
    // ==========================================

    @Test
    void shouldRejectFourthOtpRequest() {

        for (int i = 0; i < 3; i++) {

            challengeId = UUID.randomUUID();

            issueOtp();

            // Simulate cooldown completion

            redisTemplate.delete(
                    OtpRedisKeys.cooldown(cardReference)
            );
        }

        assertThatThrownBy(this::issueOtp)
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> assertThat(ex.getErrorCode())
                            .isEqualTo(
                                ErrorCode.OTP_SEND_LIMIT_EXCEEDED
                            )
                );
    }


    // ==========================================
    // TEST 4: OTP REPLAY PREVENTION
    // ==========================================

    @Test
    void shouldConsumeOtpAfterSuccessfulVerification() {

        issueOtp();

        // First verification must succeed

        assertThat(verify(CORRECT_OTP))
                .isEqualTo(
                    OtpVerificationResult.VERIFIED
                );

        // Second verification must fail

        assertThat(verify(CORRECT_OTP))
                .isEqualTo(
                    OtpVerificationResult.CHALLENGE_NOT_FOUND
                );

        // Verify OTP challenge was deleted

        assertThat(
                redisTemplate.hasKey(
                        OtpRedisKeys.challenge(cardReference)
                )
        ).isFalse();
    }


    // ==========================================
    // TEST 5: OTP CONTEXT AND CUSTOMER ISOLATION
    // ==========================================

    @Test
    void shouldRejectIncorrectChallengeContext() {

        issueOtp();

        // Another customer attempts verification

        var result = verificationService.verifyOtp(
                "another-user",
                cardReference,
                PURPOSE,
                challengeId,
                CORRECT_OTP
        );

        assertThat(result)
                .isEqualTo(
                    OtpVerificationResult.CONTEXT_MISMATCH
                );

        // OTP used for a different purpose

        var wrongPurpose =
                verificationService.verifyOtp(
                        ownerUserId,
                        cardReference,
                        OtpPurpose.CARD_DEACTIVATION,
                        challengeId,
                        CORRECT_OTP
                );

        assertThat(wrongPurpose)
                .isEqualTo(
                    OtpVerificationResult.CONTEXT_MISMATCH
                );

        // Context mismatch must not increase attempts

        assertThat(
                redisTemplate.hasKey(
                    OtpRedisKeys.failedAttempts(cardReference)
                )
        ).isFalse();

        // Actual owner can still verify

        assertThat(verify(CORRECT_OTP))
                .isEqualTo(
                    OtpVerificationResult.VERIFIED
                );
    }


    // ==========================================
    // TEST 6: FAILED ATTEMPTS ACROSS OTP RESENDS
    // ==========================================

    @Test
    void shouldPreserveFailedAttemptsAcrossResend() {

        issueOtp();

        // First incorrect attempt

        assertThat(verify(WRONG_OTP))
                .isEqualTo(
                    OtpVerificationResult.INVALID_OTP
                );

        // Simulate resend cooldown completion

        redisTemplate.delete(
                OtpRedisKeys.cooldown(cardReference)
        );

        // Generate new challenge

        challengeId = UUID.randomUUID();

        issueOtp();

        // Second incorrect attempt

        assertThat(verify(WRONG_OTP))
                .isEqualTo(
                    OtpVerificationResult.INVALID_OTP
                );

        // Third incorrect attempt

        assertThat(verify(WRONG_OTP))
                .isEqualTo(
                    OtpVerificationResult.LOCKED_NOW
                );

        // Correct OTP must also be rejected

        assertThat(verify(CORRECT_OTP))
                .isEqualTo(
                    OtpVerificationResult.LOCKED
                );

        // Verify 24-hour lock TTL

        assertThat(
                redisTemplate.getExpire(
                        OtpRedisKeys.lock(cardReference),
                        TimeUnit.SECONDS
                )
        ).isBetween(86390L, 86400L);

        // New OTP generation must be rejected

        assertThatThrownBy(this::issueOtp)
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> assertThat(ex.getErrorCode())
                            .isEqualTo(
                                ErrorCode.OTP_VERIFICATION_LOCKED
                            )
                );
    }


    // ==========================================
    // TEST 7: EXPIRED OTP
    // ==========================================

    @Test
    void shouldRejectExpiredOtp()
            throws InterruptedException {

        issueOtp();

        String key =
                OtpRedisKeys.challenge(cardReference);

        // Reduce TTL to one second for testing

        redisTemplate.expire(
                key,
                Duration.ofSeconds(1)
        );

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(5);

        // Wait for OTP expiration

        while (Boolean.TRUE.equals(
                    redisTemplate.hasKey(key))
                && System.nanoTime() < deadline) {

            Thread.sleep(100);
        }

        assertThat(redisTemplate.hasKey(key))
                .isFalse();

        // Expired OTP must be rejected

        assertThat(verify(CORRECT_OTP))
                .isEqualTo(
                    OtpVerificationResult.CHALLENGE_NOT_FOUND
                );
    }


    // ==========================================
    // TEST 8: CONCURRENT OTP VERIFICATION
    // ==========================================

    @Test
    void shouldAllowOnlyOneConcurrentVerification()
            throws Exception {

        issueOtp();

        var executor = Executors.newFixedThreadPool(2);

        CountDownLatch start = new CountDownLatch(1);

        try {

            var first = executor.submit(() -> {

                start.await();

                return verify(CORRECT_OTP);
            });

            var second = executor.submit(() -> {

                start.await();

                return verify(CORRECT_OTP);
            });

            // Start both requests together

            start.countDown();

            var results = List.of(
                    first.get(10, TimeUnit.SECONDS),
                    second.get(10, TimeUnit.SECONDS)
            );

            // Exactly one request must succeed

            assertThat(results)
                    .containsExactlyInAnyOrder(
                        OtpVerificationResult.VERIFIED,
                        OtpVerificationResult.CHALLENGE_NOT_FOUND
                    );

        } finally {

            executor.shutdownNow();
        }
    }


    // ==========================================
    // HELPER METHOD: ISSUE OTP
    // ==========================================

    private void issueOtp() {

        String mac = cryptoService.generateMac(
                ownerUserId,
                cardReference,
                PURPOSE,
                challengeId,
                CORRECT_OTP
        );

        redisService.storeChallenge(
                ownerUserId,
                cardReference,
                PURPOSE,
                challengeId,
                mac
        );
    }


    // ==========================================
    // HELPER METHOD: VERIFY OTP
    // ==========================================

    private OtpVerificationResult verify(String otp) {

        return verificationService.verifyOtp(
                ownerUserId,
                cardReference,
                PURPOSE,
                challengeId,
                otp
        );
    }
}
