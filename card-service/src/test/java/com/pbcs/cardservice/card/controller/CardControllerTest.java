
package com.pbcs.cardservice.card.controller;

import static org.mockito.Mockito.*;
import com.pbcs.cardservice.ratelimit.config.RateLimitProperties;
import com.pbcs.cardservice.ratelimit.service.RedisRateLimitService;
import com.pbcs.cardservice.ratelimit.util.RateLimitOperationResolver;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;

import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.pbcs.cardservice.card.dto.CardResponse;
import com.pbcs.cardservice.card.dto.CardSummaryResponse;
import com.pbcs.cardservice.card.dto.CreateCardRequest;
import com.pbcs.cardservice.card.enums.CardStatus;
import com.pbcs.cardservice.card.service.CardService;
import com.pbcs.cardservice.security.SecurityConfig;

@WebMvcTest(CardController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class CardControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CardService cardService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private static final String BASE_URL =
            "/api/v1/cards";

    private static final String OWNER =
            "user-101";

    private static final String CARD_REFERENCE =
            "97a84316-514a-4cb8-949c-503a40ab2672";
    
    @MockitoBean
    private RateLimitProperties rateLimitProperties;

    @MockitoBean
    private RedisRateLimitService rateLimitService;

    @MockitoBean
    private RateLimitOperationResolver operationResolver;


    // ==========================================
    // TEST 1: MISSING JWT
    // ==========================================

    @Test
    void shouldRejectUnauthenticatedRequest()
            throws Exception {

        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(cardService);
    }


    // ==========================================
    // TEST 2: INVALID JWT
    // ==========================================

    @Test
    void shouldRejectInvalidJwt() throws Exception {

        when(jwtDecoder.decode("invalid-token"))
                .thenThrow(
                    new BadJwtException("Invalid token")
                );

        mockMvc.perform(
                get(BASE_URL)
                    .header(
                        "Authorization",
                        "Bearer invalid-token"
                    )
        ).andExpect(status().isUnauthorized());

        verifyNoInteractions(cardService);
    }


    // ==========================================
    // TEST 3: INSUFFICIENT PERMISSION
    // ==========================================

    @Test
    void shouldRejectInsufficientPermission()
            throws Exception {

        mockJwt("cards.create");

        mockMvc.perform(
                get(BASE_URL)
                    .header(
                        "Authorization",
                        "Bearer test-token"
                    )
        ).andExpect(status().isForbidden());

        verifyNoInteractions(cardService);
    }


    // ==========================================
    // TEST 4: CREATE CARD
    // ==========================================

    @Test
    void shouldCreateCardSuccessfully()
            throws Exception {

        mockJwt("cards.create");

        CardResponse response = new CardResponse(
                CARD_REFERENCE,
                "Test Customer",
                "**** **** **** 4589",
                new BigDecimal("0.00"),
                "INR",
                CardStatus.PENDING_ACTIVATION,
                LocalDate.now().plusYears(3),
                LocalDateTime.now()
        );

        when(cardService.createCard(
                OWNER,
                new CreateCardRequest("Test Customer")
        )).thenReturn(response);

        mockMvc.perform(
                post(BASE_URL)
                    .header(
                        "Authorization",
                        "Bearer test-token"
                    )
                    .contentType(
                        MediaType.APPLICATION_JSON
                    )
                    .content("""
                        {
                            "cardHolderName": "Test Customer"
                        }
                        """)
        )
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.cardReference")
                .value(CARD_REFERENCE))
        .andExpect(jsonPath("$.status")
                .value("PENDING_ACTIVATION"))
        .andExpect(jsonPath("$.balance")
                .doesNotExist())
        .andExpect(jsonPath("$.maskedCardNumber")
                .doesNotExist());

        verify(cardService).createCard(
                OWNER,
                new CreateCardRequest("Test Customer")
        );
    }


    // ==========================================
    // TEST 5: GET MY CARDS
    // ==========================================

    @Test
    void shouldReturnMyCards() throws Exception {

        mockJwt("cards.read");

        CardSummaryResponse card =
                new CardSummaryResponse(
                        CARD_REFERENCE,
                        CardStatus.ACTIVE
                );

        var page = new PageImpl<>(
                List.of(card),
                PageRequest.of(0, 10),
                1
        );

        when(cardService.getMyCards(OWNER, 0, 10))
                .thenReturn(page);

        mockMvc.perform(
                get(BASE_URL)
                    .header(
                        "Authorization",
                        "Bearer test-token"
                    )
                    .param("page", "0")
                    .param("size", "10")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].cardReference")
                .value(CARD_REFERENCE))
        .andExpect(jsonPath("$.content[0].status")
                .value("ACTIVE"))
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(10))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.totalPages").value(1));

        verify(cardService).getMyCards(
                OWNER, 0, 10
        );
    }


    // ==========================================
    // TEST 6: INVALID CARDHOLDER NAME
    // ==========================================

    @Test
    void shouldRejectEmptyCardHolderName()
            throws Exception {

        mockJwt("cards.create");

        mockMvc.perform(
                post(BASE_URL)
                    .header(
                        "Authorization",
                        "Bearer test-token"
                    )
                    .contentType(
                        MediaType.APPLICATION_JSON
                    )
                    .content("""
                        {
                            "cardHolderName": ""
                        }
                        """)
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(cardService);
    }


    // ==========================================
    // TEST 7: INVALID PAGE SIZE
    // ==========================================

    @Test
    void shouldRejectInvalidPageSize()
            throws Exception {

        mockJwt("cards.read");

        mockMvc.perform(
                get(BASE_URL)
                    .header(
                        "Authorization",
                        "Bearer test-token"
                    )
                    .param("page", "0")
                    .param("size", "500")
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(cardService);
    }


    // ==========================================
    // TEST 8: DENY BY DEFAULT
    // ==========================================

    @Test
    void shouldDenyUnauthorizedReloadEndpoint()
            throws Exception {

        mockJwt("cards.read cards.create");

        mockMvc.perform(
                post(BASE_URL + "/"
                        + CARD_REFERENCE + "/reload")
                    .header(
                        "Authorization",
                        "Bearer test-token"
                    )
                    .contentType(
                        MediaType.APPLICATION_JSON
                    )
                    .content("""
                        {
                            "amount": 2000.00
                        }
                        """)
        ).andExpect(status().isForbidden());

        verifyNoInteractions(cardService);
    }


    // ==========================================
    // HELPER: MOCK JWT
    // ==========================================

    private void mockJwt(String scope) {

        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(OWNER)
                .issuer("http://localhost:8081")
                .audience(List.of("card-service"))
                .issuedAt(Instant.now())
                .expiresAt(
                    Instant.now().plusSeconds(900)
                )
                .claim("scope", scope)
                .build();

        when(jwtDecoder.decode("test-token"))
                .thenReturn(jwt);
    }
}
