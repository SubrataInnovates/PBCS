
package com.pbcs.cardservice.transaction.controller;

import static org.mockito.Mockito.*;
import com.pbcs.cardservice.ratelimit.config.RateLimitProperties;
import com.pbcs.cardservice.ratelimit.service.RedisRateLimitService;
import com.pbcs.cardservice.ratelimit.util.RateLimitOperationResolver;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import com.pbcs.cardservice.security.SecurityConfig;
import com.pbcs.cardservice.transaction.dto.CardTransactionResponse;
import com.pbcs.cardservice.transaction.dto.TransactionCursorResponse;
import com.pbcs.cardservice.transaction.dto.TransactionPageResponse;
import com.pbcs.cardservice.transaction.enums.TransactionType;
import com.pbcs.cardservice.transaction.service.CardTransactionQueryService;

@WebMvcTest(CardTransactionQueryController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class CardTransactionQueryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CardTransactionQueryService queryService;

    @MockitoBean
    private JwtDecoder jwtDecoder;
    
    @MockitoBean
    private RateLimitProperties rateLimitProperties;

    @MockitoBean
    private RedisRateLimitService rateLimitService;

    @MockitoBean
    private RateLimitOperationResolver operationResolver;

    private static final String OWNER = "user-101";

    private static final String READ_SCOPE =
            "cards.transactions.read";

    private static final UUID CARD_REFERENCE =
            UUID.fromString(
                "97a84316-514a-4cb8-949c-503a40ab2672"
            );

    private static final UUID TRANSACTION_REFERENCE =
            UUID.fromString(
                "a8b0e536-019b-4ef5-b064-ec107edaf16b"
            );

    private static final String HISTORY_URL =
            "/api/v1/cards/" + CARD_REFERENCE
            + "/transactions";

    private static final String CURSOR_URL =
            HISTORY_URL + "/cursor";

    private static final String DETAILS_URL =
            "/api/v1/transactions/" + TRANSACTION_REFERENCE;


    // ==========================================
    // TEST 1: MISSING JWT
    // ==========================================

    @Test
    void shouldRejectUnauthenticatedRequest()
            throws Exception {

        mockMvc.perform(get(HISTORY_URL))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(queryService);
    }


    // ==========================================
    // TEST 2: INSUFFICIENT PERMISSION
    // ==========================================

    @Test
    void shouldRejectInsufficientPermission()
            throws Exception {

        mockJwt("cards.read");

        mockMvc.perform(authenticatedGet(HISTORY_URL))
                .andExpect(status().isForbidden());

        mockMvc.perform(authenticatedGet(CURSOR_URL))
                .andExpect(status().isForbidden());

        mockMvc.perform(authenticatedGet(DETAILS_URL))
                .andExpect(status().isForbidden());

        verifyNoInteractions(queryService);
    }


    // ==========================================
    // TEST 3: OFFSET PAGINATION
    // ==========================================

    @Test
    void shouldReturnOffsetBasedHistory()
            throws Exception {

        mockJwt(READ_SCOPE);

        var response = new TransactionPageResponse(
                List.of(createTransactionResponse()),
                0,
                10,
                1,
                1,
                true,
                true
        );

        when(queryService.getTransactionHistory(
                OWNER, CARD_REFERENCE, 0, 10
        )).thenReturn(response);

        mockMvc.perform(authenticatedGet(HISTORY_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[0].transactionReference")
                        .value(TRANSACTION_REFERENCE.toString()));

        verify(queryService).getTransactionHistory(
                OWNER, CARD_REFERENCE, 0, 10
        );
    }


    // ==========================================
    // TEST 4: FIRST CURSOR PAGE
    // ==========================================

    @Test
    void shouldReturnFirstCursorPage()
            throws Exception {

        mockJwt(READ_SCOPE);

        var response = new TransactionCursorResponse(
                List.of(createTransactionResponse()),
                1,
                true,
                "next-cursor-value"
        );

        when(queryService.getTransactionHistoryByCursor(
                OWNER, CARD_REFERENCE, null, 1
        )).thenReturn(response);

        mockMvc.perform(
                authenticatedGet(CURSOR_URL)
                    .param("size", "1")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasNext").value(true))
        .andExpect(jsonPath("$.nextCursor")
                .value("next-cursor-value"))
        .andExpect(jsonPath("$.content.length()").value(1));

        verify(queryService).getTransactionHistoryByCursor(
                OWNER, CARD_REFERENCE, null, 1
        );
    }


    // ==========================================
    // TEST 5: SUBSEQUENT CURSOR PAGE
    // ==========================================

    @Test
    void shouldReturnNextCursorPage()
            throws Exception {

        mockJwt(READ_SCOPE);

        var response = new TransactionCursorResponse(
                List.of(createTransactionResponse()),
                10,
                false,
                null
        );

        when(queryService.getTransactionHistoryByCursor(
                OWNER,
                CARD_REFERENCE,
                "previous-cursor",
                10
        )).thenReturn(response);

        mockMvc.perform(
                authenticatedGet(CURSOR_URL)
                    .param("cursor", "previous-cursor")
                    .param("size", "10")
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasNext").value(false))
        .andExpect(jsonPath("$.nextCursor").doesNotExist());

        verify(queryService).getTransactionHistoryByCursor(
                OWNER,
                CARD_REFERENCE,
                "previous-cursor",
                10
        );
    }


    // ==========================================
    // TEST 6: INDIVIDUAL TRANSACTION
    // ==========================================

    @Test
    void shouldReturnTransactionDetails()
            throws Exception {

        mockJwt(READ_SCOPE);

        when(queryService.getTransactionByReference(
                OWNER, TRANSACTION_REFERENCE
        )).thenReturn(createTransactionResponse());

        mockMvc.perform(authenticatedGet(DETAILS_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionReference")
                        .value(TRANSACTION_REFERENCE.toString()))
                .andExpect(jsonPath("$.transactionType")
                        .value("RELOAD"))
                .andExpect(jsonPath("$.amount").value(1000))
                .andExpect(jsonPath("$.balanceAfter").value(6000));

        verify(queryService).getTransactionByReference(
                OWNER, TRANSACTION_REFERENCE
        );
    }


    // ==========================================
    // TEST 7: INVALID PAGE SIZE
    // ==========================================

    @Test
    void shouldRejectInvalidPageSize()
            throws Exception {

        mockJwt(READ_SCOPE);

        mockMvc.perform(
                authenticatedGet(HISTORY_URL)
                    .param("size", "500")
        ).andExpect(status().isBadRequest());

        mockMvc.perform(
                authenticatedGet(CURSOR_URL)
                    .param("size", "0")
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(queryService);
    }


    // ==========================================
    // TEST 8: INVALID UUID
    // ==========================================

    @Test
    void shouldRejectInvalidUUID()
            throws Exception {

        mockJwt(READ_SCOPE);

        mockMvc.perform(
                authenticatedGet(
                    "/api/v1/cards/invalid-uuid/transactions"
                )
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(queryService);
    }


    // ==========================================
    // TEST 9: INVALID CURSOR
    // ==========================================

    @Test
    void shouldRejectInvalidCursor()
            throws Exception {

        mockJwt(READ_SCOPE);

        when(queryService.getTransactionHistoryByCursor(
                OWNER,
                CARD_REFERENCE,
                "invalid-cursor",
                10
        )).thenThrow(
                new BusinessException(
                        ErrorCode.INVALID_CURSOR
                )
        );

        mockMvc.perform(
                authenticatedGet(CURSOR_URL)
                    .param("cursor", "invalid-cursor")
        )
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code")
                .value("INVALID_CURSOR"));
    }


    // ==========================================
    // TEST 10: UNAUTHORIZED TRANSACTION ACCESS
    // ==========================================

    @Test
    void shouldRejectAnotherUsersTransaction()
            throws Exception {

        mockJwt(READ_SCOPE);

        when(queryService.getTransactionByReference(
                OWNER, TRANSACTION_REFERENCE
        )).thenThrow(
                new BusinessException(
                        ErrorCode.TRANSACTION_NOT_FOUND
                )
        );

        mockMvc.perform(authenticatedGet(DETAILS_URL))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("TRANSACTION_NOT_FOUND"));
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
    // HELPER: AUTHENTICATED GET REQUEST
    // ==========================================

    private MockHttpServletRequestBuilder authenticatedGet(
            String url) {

        return get(url)
                .header(
                    "Authorization",
                    "Bearer test-token"
                );
    }


    // ==========================================
    // HELPER: TRANSACTION RESPONSE
    // ==========================================

    private CardTransactionResponse createTransactionResponse() {

        return new CardTransactionResponse(
                TRANSACTION_REFERENCE.toString(),
                CARD_REFERENCE.toString(),
                TransactionType.RELOAD,
                new BigDecimal("1000.00"),
                new BigDecimal("5000.00"),
                new BigDecimal("6000.00"),
                "INR",
                "Test reload",
                LocalDateTime.of(
                    2026, 12, 10, 10, 30
                )
        );
    }
}
