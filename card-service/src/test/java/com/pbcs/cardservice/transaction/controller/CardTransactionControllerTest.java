
package com.pbcs.cardservice.transaction.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.security.SecurityConfig;
import com.pbcs.cardservice.transaction.dto.CardTransactionRequest;
import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;
import com.pbcs.cardservice.transaction.enums.TransactionType;
import com.pbcs.cardservice.transaction.service.CardTransactionService;
import com.pbcs.cardservice.ratelimit.config.RateLimitProperties;
import com.pbcs.cardservice.ratelimit.service.RedisRateLimitService;
import com.pbcs.cardservice.ratelimit.util.RateLimitOperationResolver;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
@WebMvcTest(CardTransactionController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class CardTransactionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CardTransactionService transactionService;
    @MockitoBean
    private RateLimitProperties rateLimitProperties;

    @MockitoBean
    private RedisRateLimitService rateLimitService;

    @MockitoBean
    private RateLimitOperationResolver operationResolver;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private static final String OWNER = "user-101";

    private static final String CARD_REFERENCE =
            "97a84316-514a-4cb8-949c-503a40ab2672";

    private static final String TRANSACTION_REFERENCE =
            "a8b0e536-019b-4ef5-b064-ec107edaf16b";

    private static final String BASE_URL =
            "/api/v1/cards/" + CARD_REFERENCE;

    private static final String IDEMPOTENCY_KEY =
            "transaction-key-001";

    private static final String REQUEST_BODY = """
            {
                "amount": 2000.00,
                "description": "Test transaction"
            }
            """;


    // ==========================================
    // TEST 1: MISSING JWT
    // ==========================================

    @Test
    void shouldRejectUnauthenticatedRequest()
            throws Exception {

        mockMvc.perform(
                post(BASE_URL + "/reload")
                    .header(
                        "Idempotency-Key",
                        IDEMPOTENCY_KEY
                    )
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(REQUEST_BODY)
        ).andExpect(status().isUnauthorized());

        verifyNoInteractions(transactionService);
    }


    // ==========================================
    // TEST 2: UNAUTHORIZED RELOAD
    // ==========================================

    @Test
    void shouldRejectUnauthorizedReload()
            throws Exception {

        mockJwt("cards.debit");

        mockMvc.perform(
                transactionRequest(
                        "reload",
                        IDEMPOTENCY_KEY,
                        REQUEST_BODY
                )
        ).andExpect(status().isForbidden());

        verifyNoInteractions(transactionService);
    }


    // ==========================================
    // TEST 3: UNAUTHORIZED DEBIT
    // ==========================================

    @Test
    void shouldRejectUnauthorizedDebit()
            throws Exception {

        mockJwt("cards.reload");

        mockMvc.perform(
                transactionRequest(
                        "debit",
                        IDEMPOTENCY_KEY,
                        REQUEST_BODY
                )
        ).andExpect(status().isForbidden());

        verifyNoInteractions(transactionService);
    }


    // ==========================================
    // TEST 4: SUCCESSFUL RELOAD
    // ==========================================

    @Test
    void shouldReloadCardSuccessfully()
            throws Exception {

        mockJwt("cards.reload");

        var request = createRequest();

        var response = createResponse(
                TransactionType.RELOAD,
                "5000.00",
                "7000.00"
        );

        when(transactionService.reloadCard(
                OWNER,
                CARD_REFERENCE,
                IDEMPOTENCY_KEY,
                request
        )).thenReturn(response);

        mockMvc.perform(
                transactionRequest(
                        "reload",
                        IDEMPOTENCY_KEY,
                        REQUEST_BODY
                )
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.transactionReference")
                .value(TRANSACTION_REFERENCE))
        .andExpect(jsonPath("$.transactionType")
                .value("RELOAD"))
        .andExpect(jsonPath("$.amount").value(2000))
        .andExpect(jsonPath("$.balanceBefore").value(5000))
        .andExpect(jsonPath("$.balanceAfter").value(7000));

        verify(transactionService).reloadCard(
                OWNER,
                CARD_REFERENCE,
                IDEMPOTENCY_KEY,
                request
        );
    }


    // ==========================================
    // TEST 5: SUCCESSFUL DEBIT
    // ==========================================

    @Test
    void shouldDebitCardSuccessfully()
            throws Exception {

        mockJwt("cards.debit");

        var request = createRequest();

        var response = createResponse(
                TransactionType.DEBIT,
                "5000.00",
                "3000.00"
        );

        when(transactionService.debitCard(
                OWNER,
                CARD_REFERENCE,
                IDEMPOTENCY_KEY,
                request
        )).thenReturn(response);

        mockMvc.perform(
                transactionRequest(
                        "debit",
                        IDEMPOTENCY_KEY,
                        REQUEST_BODY
                )
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.transactionReference")
                .value(TRANSACTION_REFERENCE))
        .andExpect(jsonPath("$.transactionType")
                .value("DEBIT"))
        .andExpect(jsonPath("$.balanceAfter").value(3000));

        verify(transactionService).debitCard(
                OWNER,
                CARD_REFERENCE,
                IDEMPOTENCY_KEY,
                request
        );
    }


    // ==========================================
    // TEST 6: MISSING IDEMPOTENCY KEY
    // ==========================================

    @Test
    void shouldRejectMissingIdempotencyKey()
            throws Exception {

        mockJwt("cards.reload");

        mockMvc.perform(
                transactionRequest(
                        "reload",
                        null,
                        REQUEST_BODY
                )
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(transactionService);
    }


    // ==========================================
    // TEST 7: NEGATIVE AMOUNT
    // ==========================================

    @Test
    void shouldRejectNegativeAmount()
            throws Exception {

        mockJwt("cards.reload");

        mockMvc.perform(
                transactionRequest(
                        "reload",
                        IDEMPOTENCY_KEY,
                        """
                        {
                            "amount": -2000.00,
                            "description": "Invalid amount"
                        }
                        """
                )
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(transactionService);
    }


    // ==========================================
    // TEST 8: INVALID CARD REFERENCE
    // ==========================================

    @Test
    void shouldRejectInvalidCardReference()
            throws Exception {

        mockJwt("cards.reload");

        mockMvc.perform(
                post("/api/v1/cards/invalid-uuid/reload")
                    .header(
                        "Authorization",
                        "Bearer test-token"
                    )
                    .header(
                        "Idempotency-Key",
                        IDEMPOTENCY_KEY
                    )
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(REQUEST_BODY)
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(transactionService);
    }


    // ==========================================
    // TEST 9: IDEMPOTENCY CONFLICT
    // ==========================================

    @Test
    void shouldRejectIdempotencyConflict()
            throws Exception {

        mockJwt("cards.reload");

        when(transactionService.reloadCard(
                OWNER,
                CARD_REFERENCE,
                IDEMPOTENCY_KEY,
                createRequest()
        )).thenThrow(
                new BusinessException(
                        ErrorCode.IDEMPOTENCY_KEY_CONFLICT
                )
        );

        mockMvc.perform(
                transactionRequest(
                        "reload",
                        IDEMPOTENCY_KEY,
                        REQUEST_BODY
                )
        )
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code")
                .value("IDEMPOTENCY_KEY_CONFLICT"));
    }


    // ==========================================
    // TEST 10: INSUFFICIENT BALANCE
    // ==========================================

    @Test
    void shouldRejectInsufficientBalance()
            throws Exception {

        mockJwt("cards.debit");

        when(transactionService.debitCard(
                OWNER,
                CARD_REFERENCE,
                IDEMPOTENCY_KEY,
                createRequest()
        )).thenThrow(
                new BusinessException(
                        ErrorCode.INSUFFICIENT_BALANCE
                )
        );

        mockMvc.perform(
                transactionRequest(
                        "debit",
                        IDEMPOTENCY_KEY,
                        REQUEST_BODY
                )
        )
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code")
                .value("INSUFFICIENT_BALANCE"));
    }


    // ==========================================
    // TEST 11: CARD NOT FOUND
    // ==========================================

    @Test
    void shouldRejectCardNotFound()
            throws Exception {

        mockJwt("cards.reload");

        when(transactionService.reloadCard(
                OWNER,
                CARD_REFERENCE,
                IDEMPOTENCY_KEY,
                createRequest()
        )).thenThrow(
                new BusinessException(
                        ErrorCode.CARD_NOT_FOUND
                )
        );

        mockMvc.perform(
                transactionRequest(
                        "reload",
                        IDEMPOTENCY_KEY,
                        REQUEST_BODY
                )
        )
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code")
                .value("CARD_NOT_FOUND"));
    }


    // ==========================================
    // TEST 12: INVALID IDEMPOTENCY KEY
    // ==========================================

    @Test
    void shouldRejectInvalidIdempotencyKey()
            throws Exception {

        mockJwt("cards.reload");

        String invalidKey = "invalid key!";

        when(transactionService.reloadCard(
                OWNER,
                CARD_REFERENCE,
                invalidKey,
                createRequest()
        )).thenThrow(
                new BusinessException(
                        ErrorCode.INVALID_IDEMPOTENCY_KEY
                )
        );

        mockMvc.perform(
                transactionRequest(
                        "reload",
                        invalidKey,
                        REQUEST_BODY
                )
        )
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code")
                .value("INVALID_IDEMPOTENCY_KEY"));
    }


    // ==========================================
    // HELPER: MOCK JWT
    // ==========================================

    private void mockJwt(String scope) {

        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(OWNER)
                .issuedAt(Instant.now())
                .expiresAt(
                    Instant.now().plusSeconds(900)
                )
                .claim("scope", scope)
                .build();

        when(jwtDecoder.decode("test-token"))
                .thenReturn(jwt);
    }


    // ==========================================
    // HELPER: CREATE TRANSACTION REQUEST
    // ==========================================

    private CardTransactionRequest createRequest() {

        return new CardTransactionRequest(
                new BigDecimal("2000.00"),
                "Test transaction"
        );
    }


    // ==========================================
    // HELPER: CREATE TRANSACTION RESPONSE
    // ==========================================

    private CardTransactionResponse createResponse(
            TransactionType type,
            String balanceBefore,
            String balanceAfter) {

        return new CardTransactionResponse(
                TRANSACTION_REFERENCE,
                CARD_REFERENCE,
                type,
                new BigDecimal("2000.00"),
                new BigDecimal(balanceBefore),
                new BigDecimal(balanceAfter),
                "INR",
                "Test transaction",
                LocalDateTime.now(ZoneOffset.UTC)
        );
    }


    // ==========================================
    // HELPER: BUILD HTTP REQUEST
    // ==========================================

    private MockHttpServletRequestBuilder transactionRequest(
            String operation,
            String idempotencyKey,
            String body) {

        var request = post(BASE_URL + "/" + operation)
                .header(
                    "Authorization",
                    "Bearer test-token"
                )
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);

        if (idempotencyKey != null) {

            request.header(
                    "Idempotency-Key",
                    idempotencyKey
            );
        }

        return request;
    }
}
