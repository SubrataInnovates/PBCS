
package com.pbcs.cardservice.ratelimit.util;

import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import com.pbcs.cardservice.ratelimit.enums.RateLimitOperation;

import jakarta.servlet.http.HttpServletRequest;

@Component
public class RateLimitOperationResolver {

    private final AntPathMatcher pathMatcher =
            new AntPathMatcher();

    public Optional<RateLimitOperation> resolve(
            HttpServletRequest request) {

        String method = request.getMethod();

        String path = request.getRequestURI()
                .substring(
                        request.getContextPath().length()
                );


        // ==========================================
        // POST REQUESTS
        // ==========================================

        if ("POST".equals(method)) {

            if (matches("/api/v1/cards", path)) {

                return Optional.of(
                        RateLimitOperation.CREATE_CARD
                );
            }

            if (matches(
                    "/api/v1/cards/*/reload", path)) {

                return Optional.of(
                        RateLimitOperation.RELOAD
                );
            }

            if (matches(
                    "/api/v1/cards/*/debit", path)) {

                return Optional.of(
                        RateLimitOperation.DEBIT
                );
            }


            // OTP REQUEST ENDPOINTS

            if (matches(
                    "/api/v1/cards/*/activation/otp", path)

                    || matches(
                    "/api/v1/cards/*/deactivation/otp", path)

                    || matches(
                    "/api/v1/cards/*/details/otp", path)

                    || matches(
                    "/api/v1/cards/*/unblock/otp", path)) {

                return Optional.of(
                        RateLimitOperation.OTP_REQUEST
                );
            }


            // OTP VERIFICATION ENDPOINTS

            if (matches(
                    "/api/v1/cards/*/activate", path)

                    || matches(
                    "/api/v1/cards/*/deactivate", path)

                    || matches(
                    "/api/v1/cards/*/details/verify", path)

                    || matches(
                    "/api/v1/cards/*/unblock", path)) {

                return Optional.of(
                        RateLimitOperation.OTP_VERIFY
                );
            }
        }


        // ==========================================
        // GET REQUESTS
        // ==========================================

        if ("GET".equals(method)) {

            if (matches("/api/v1/cards", path)) {

                return Optional.of(
                        RateLimitOperation.LIST_CARDS
                );
            }

            if (matches(
                    "/api/v1/cards/*/transactions", path)

                    || matches(
                    "/api/v1/cards/*/transactions/cursor", path)

                    || matches(
                    "/api/v1/transactions/*", path)) {

                return Optional.of(
                        RateLimitOperation.TRANSACTION_HISTORY
                );
            }
        }


        // No configured rate limit for this endpoint

        return Optional.empty();
    }


    private boolean matches(
            String pattern,
            String path) {

        return pathMatcher.match(pattern, path);
    }
}

