
package com.pbcs.cardservice.card.controller;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import com.pbcs.cardservice.ratelimit.config.RateLimitProperties;
import com.pbcs.cardservice.ratelimit.service.RedisRateLimitService;
import com.pbcs.cardservice.ratelimit.util.RateLimitOperationResolver;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.pbcs.cardservice.card.dto.ActivationOtpResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;
import com.pbcs.cardservice.card.enums.CardStatus;
import com.pbcs.cardservice.card.service.CardActivationService;
import com.pbcs.cardservice.security.SecurityConfig;

@WebMvcTest(CardActivationController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class CardActivationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CardActivationService activationService;
    

    @MockitoBean
    private JwtDecoder jwtDecoder;
    
    @MockitoBean
    private RateLimitProperties rateLimitProperties;

    @MockitoBean
    private RedisRateLimitService rateLimitService;

    @MockitoBean
    private RateLimitOperationResolver operationResolver;
    

    private static final String OWNER = "user-101";

    private static final UUID CARD_REFERENCE =
            UUID.randomUUID();

    private static final UUID CHALLENGE_ID =
            UUID.randomUUID();

    private static final String BASE_URL =
            "/api/v1/cards/" + CARD_REFERENCE;


    // TEST 1: MISSING JWT

    @Test
    void shouldRejectUnauthenticatedRequest()
            throws Exception {

        mockMvc.perform(
                post(BASE_URL + "/activation/otp")
        ).andExpect(
                status().isUnauthorized()
        );

        verifyNoInteractions(activationService);
    }


    // TEST 2: MISSING ACTIVATION SCOPE

    @Test
    void shouldRejectMissingActivationScope()
            throws Exception {

        mockMvc.perform(
                post(BASE_URL + "/activation/otp")

                .with(jwt()
                    .jwt(token -> token.subject(OWNER))
                    .authorities(
                        new SimpleGrantedAuthority(
                            "SCOPE_cards.read"
                        )
                    )
                )
        ).andExpect(
                status().isForbidden()
        );

        verifyNoInteractions(activationService);
    }


    // TEST 3: REQUEST OTP SUCCESSFULLY

    @Test
    void shouldRequestOtpWithValidScope()
            throws Exception {

        when(
            activationService.requestActivationOtp(
                    OWNER,
                    CARD_REFERENCE
            )
        ).thenReturn(
                new ActivationOtpResponse(
                        CHALLENGE_ID,
                        300
                )
        );

        mockMvc.perform(
                post(BASE_URL + "/activation/otp")

                .with(jwt()
                    .jwt(token -> token.subject(OWNER))
                    .authorities(
                        new SimpleGrantedAuthority(
                            "SCOPE_cards.activate"
                        )
                    )
                )
        )
        .andExpect(status().isOk())

        .andExpect(
            jsonPath("$.challengeId")
                .value(CHALLENGE_ID.toString())
        )

        .andExpect(
            jsonPath("$.expiresInSeconds")
                .value(300)
        )

        .andExpect(
            jsonPath("$.otp").doesNotExist()
        );
    }


    // TEST 4: ACTIVATE CARD SUCCESSFULLY

    @Test
    void shouldActivateCard()
            throws Exception {

        when(
            activationService.activateCard(
                    OWNER,
                    CARD_REFERENCE,
                    CHALLENGE_ID,
                    "123456"
            )
        ).thenReturn(
                new CardSummaryResponse(
                        CARD_REFERENCE.toString(),
                        CardStatus.ACTIVE
                )
        );

        mockMvc.perform(
                post(BASE_URL + "/activate")

                .with(jwt()
                    .jwt(token -> token.subject(OWNER))
                    .authorities(
                        new SimpleGrantedAuthority(
                            "SCOPE_cards.activate"
                        )
                    )
                )

                .contentType(MediaType.APPLICATION_JSON)

                .content("""
                    {
                        "challengeId": "%s",
                        "otp": "123456"
                    }
                    """.formatted(CHALLENGE_ID))
        )

        .andExpect(status().isOk())

        .andExpect(
            jsonPath("$.status").value("ACTIVE")
        );
    }


    // TEST 5: INVALID OTP FORMAT

    @Test
    void shouldRejectInvalidOtpFormat()
            throws Exception {

        mockMvc.perform(
                post(BASE_URL + "/activate")

                .with(jwt()
                    .jwt(token -> token.subject(OWNER))
                    .authorities(
                        new SimpleGrantedAuthority(
                            "SCOPE_cards.activate"
                        )
                    )
                )

                .contentType(MediaType.APPLICATION_JSON)

                .content("""
                    {
                        "challengeId": "%s",
                        "otp": "123"
                    }
                    """.formatted(CHALLENGE_ID))
        )

        .andExpect(
                status().isBadRequest()
        );

        verifyNoInteractions(activationService);
    }
}
