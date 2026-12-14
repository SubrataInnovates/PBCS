
package com.pbcs.cardservice.ratelimit.util;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.mock.web.MockHttpServletRequest;

import com.pbcs.cardservice.ratelimit.enums.RateLimitOperation;

class RateLimitOperationResolverTest {

    private final RateLimitOperationResolver resolver =
            new RateLimitOperationResolver();


    // ==========================================
    // VERIFY ALL 15 PROTECTED API ENDPOINTS
    // ==========================================

    @ParameterizedTest
    @CsvSource({

        "POST, /api/v1/cards, CREATE_CARD",

        "GET, /api/v1/cards, LIST_CARDS",

        "POST, /api/v1/cards/123/reload, RELOAD",

        "POST, /api/v1/cards/123/debit, DEBIT",

        "GET, /api/v1/cards/123/transactions, TRANSACTION_HISTORY",

        "GET, /api/v1/cards/123/transactions/cursor, TRANSACTION_HISTORY",

        "GET, /api/v1/transactions/456, TRANSACTION_HISTORY",

        "POST, /api/v1/cards/123/activation/otp, OTP_REQUEST",

        "POST, /api/v1/cards/123/deactivation/otp, OTP_REQUEST",

        "POST, /api/v1/cards/123/details/otp, OTP_REQUEST",

        "POST, /api/v1/cards/123/unblock/otp, OTP_REQUEST",

        "POST, /api/v1/cards/123/activate, OTP_VERIFY",

        "POST, /api/v1/cards/123/deactivate, OTP_VERIFY",

        "POST, /api/v1/cards/123/details/verify, OTP_VERIFY",

        "POST, /api/v1/cards/123/unblock, OTP_VERIFY"

    })
    void shouldResolveProtectedEndpoints(
            String method,
            String path,
            RateLimitOperation expectedOperation) {

        MockHttpServletRequest request =
                new MockHttpServletRequest(
                        method,
                        path
                );

        assertThat(resolver.resolve(request))
                .contains(expectedOperation);
    }


    // ==========================================
    // UNMATCHED ENDPOINTS AND HTTP METHODS
    // ==========================================

    @ParameterizedTest
    @CsvSource({

        "GET, /actuator/health",

        "GET, /actuator/info",

        "GET, /api/v1/cards/123/reload",

        "DELETE, /api/v1/cards",

        "PUT, /api/v1/cards",

        "POST, /api/v1/unknown",

        "POST, /api/v1/cards/123/unknown"

    })
    void shouldIgnoreUnmatchedEndpoints(
            String method,
            String path) {

        MockHttpServletRequest request =
                new MockHttpServletRequest(
                        method,
                        path
                );

        assertThat(resolver.resolve(request))
                .isEmpty();
    }


    // ==========================================
    // DIFFERENT CARDS SHARE THE SAME OPERATION
    // ==========================================

    @Test
    void shouldResolveSameOperationForDifferentCards() {

        MockHttpServletRequest requestOne =
                new MockHttpServletRequest(
                        "POST",
                        "/api/v1/cards/111/reload"
                );

        MockHttpServletRequest requestTwo =
                new MockHttpServletRequest(
                        "POST",
                        "/api/v1/cards/222/reload"
                );

        assertThat(resolver.resolve(requestOne))
                .contains(RateLimitOperation.RELOAD);

        assertThat(resolver.resolve(requestTwo))
                .contains(RateLimitOperation.RELOAD);
    }


    // ==========================================
    // SUPPORT APPLICATION CONTEXT PATH
    // ==========================================

    @Test
    void shouldSupportContextPath() {

        MockHttpServletRequest request =
                new MockHttpServletRequest(
                        "POST",
                        "/card-service/api/v1/cards/123/reload"
                );

        request.setContextPath("/card-service");

        assertThat(resolver.resolve(request))
                .contains(RateLimitOperation.RELOAD);
    }


    // ==========================================
    // QUERY PARAMETERS MUST NOT CHANGE POLICY
    // ==========================================

    @Test
    void shouldIgnoreQueryParameters() {

        MockHttpServletRequest request =
                new MockHttpServletRequest(
                        "GET",
                        "/api/v1/cards"
                );

        request.setQueryString(
                "page=1&size=20"
        );

        assertThat(resolver.resolve(request))
                .contains(RateLimitOperation.LIST_CARDS);
    }
}
