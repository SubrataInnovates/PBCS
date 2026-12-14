
package com.pbcs.cardservice.otp.service;

import static org.assertj.core.api.Assertions.*;

import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.pbcs.cardservice.otp.enums.OtpPurpose;

class OtpCryptoServiceTest {

    private static final String TEST_SECRET =
            Base64.getEncoder()
                    .encodeToString(new byte[32]);

    private final OtpCryptoService otpService =
            new OtpCryptoService(TEST_SECRET);

    private static final String OWNER = "user-101";

    private static final UUID CARD_REFERENCE =
            UUID.randomUUID();

    private static final UUID CHALLENGE_ID =
            UUID.randomUUID();


    // TEST 1: OTP FORMAT

    @Test
    void shouldGenerateSixDigitOtp() {

        for (int i = 0; i < 100; i++) {

            String otp = otpService.generateOtp();

            assertThat(otp)
                    .matches("[0-9]{6}");
        }
    }


    // TEST 2: HMAC FORMAT

    @Test
    void shouldGenerateValidMac() {

        String mac = otpService.generateMac(
                OWNER,
                CARD_REFERENCE,
                OtpPurpose.CARD_ACTIVATION,
                CHALLENGE_ID,
                "123456"
        );

        assertThat(mac)
                .matches("[a-f0-9]{64}");
    }


    // TEST 3: SAME INPUT SAME HMAC

    @Test
    void shouldGenerateSameMacForSameInput() {

        String first = generateMac("123456");

        String second = generateMac("123456");

        assertThat(first).isEqualTo(second);
    }


    // TEST 4: DIFFERENT OTP

    @Test
    void shouldGenerateDifferentMacForDifferentOtp() {

        assertThat(generateMac("123456"))
                .isNotEqualTo(generateMac("654321"));
    }


    // TEST 5: DIFFERENT PURPOSE

    @Test
    void shouldBindMacToOtpPurpose() {

        String activationMac = generateMac("123456");

        String deactivationMac =
                otpService.generateMac(
                        OWNER,
                        CARD_REFERENCE,
                        OtpPurpose.CARD_DEACTIVATION,
                        CHALLENGE_ID,
                        "123456"
                );

        assertThat(activationMac)
                .isNotEqualTo(deactivationMac);
    }


    // TEST 6: DIFFERENT OWNER

    @Test
    void shouldBindMacToCustomer() {

        String originalMac = generateMac("123456");

        String anotherUserMac =
                otpService.generateMac(
                        "user-102",
                        CARD_REFERENCE,
                        OtpPurpose.CARD_ACTIVATION,
                        CHALLENGE_ID,
                        "123456"
                );

        assertThat(originalMac)
                .isNotEqualTo(anotherUserMac);
    }


    // TEST 7: DIFFERENT CHALLENGE

    @Test
    void shouldBindMacToChallenge() {

        String originalMac = generateMac("123456");

        String anotherChallengeMac =
                otpService.generateMac(
                        OWNER,
                        CARD_REFERENCE,
                        OtpPurpose.CARD_ACTIVATION,
                        UUID.randomUUID(),
                        "123456"
                );

        assertThat(originalMac)
                .isNotEqualTo(anotherChallengeMac);
    }


    // TEST 8: DIFFERENT CARD

    @Test
    void shouldBindMacToCard() {

        String originalMac = generateMac("123456");

        String anotherCardMac =
                otpService.generateMac(
                        OWNER,
                        UUID.randomUUID(),
                        OtpPurpose.CARD_ACTIVATION,
                        CHALLENGE_ID,
                        "123456"
                );

        assertThat(originalMac)
                .isNotEqualTo(anotherCardMac);
    }


    // TEST 9: INVALID OTP

    @Test
    void shouldRejectInvalidOtp() {

        assertThatThrownBy(() ->
                generateMac("12345")
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                generateMac("abcdef")
        ).isInstanceOf(IllegalArgumentException.class);
    }


    // TEST 10: WEAK SECRET KEY

    @Test
    void shouldRejectShortSecretKey() {

        String shortSecret = Base64.getEncoder()
                .encodeToString(new byte[8]);

        assertThatThrownBy(() ->
                new OtpCryptoService(shortSecret)
        ).isInstanceOf(IllegalStateException.class);
    }


    // HELPER METHOD

    private String generateMac(String otp) {

        return otpService.generateMac(
                OWNER,
                CARD_REFERENCE,
                OtpPurpose.CARD_ACTIVATION,
                CHALLENGE_ID,
                otp
        );
    }
}
