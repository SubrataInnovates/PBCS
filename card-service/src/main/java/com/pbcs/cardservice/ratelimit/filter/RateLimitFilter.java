
package com.pbcs.cardservice.ratelimit.filter;

import java.io.IOException;
import java.util.Optional;

import org.springframework.dao.DataAccessException;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import org.springframework.web.filter.OncePerRequestFilter;

import com.pbcs.cardservice.ratelimit.config.RateLimitProperties;
import com.pbcs.cardservice.ratelimit.dto.RateLimitResult;
import com.pbcs.cardservice.ratelimit.enums.RateLimitFailurePolicy;
import com.pbcs.cardservice.ratelimit.enums.RateLimitOperation;
import com.pbcs.cardservice.ratelimit.service.RedisRateLimitService;
import com.pbcs.cardservice.ratelimit.util.RateLimitOperationResolver;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private final RedisRateLimitService rateLimitService;

    private final RateLimitProperties properties;

    private final RateLimitOperationResolver operationResolver;


    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)

            throws ServletException, IOException {


        // ==========================================
        // CHECK WHETHER RATE LIMITING IS ENABLED
        // ==========================================

        if (!properties.isEnabled()) {

            filterChain.doFilter(request, response);

            return;
        }


        // ==========================================
        // GET AUTHENTICATED JWT
        // ==========================================

        Authentication authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        if (!(authentication
                instanceof JwtAuthenticationToken jwtAuth)

                || !authentication.isAuthenticated()) {

            filterChain.doFilter(request, response);

            return;
        }


        String userId =
                jwtAuth.getToken().getSubject();


        // ==========================================
        // IDENTIFY API OPERATION
        // ==========================================

        Optional<RateLimitOperation> resolvedOperation =
                operationResolver.resolve(request);

        if (resolvedOperation.isEmpty()) {

            filterChain.doFilter(request, response);

            return;
        }

        RateLimitOperation operation =
                resolvedOperation.get();


        // ==========================================
        // GET CONFIGURED RATE LIMIT POLICY
        // ==========================================

        RateLimitProperties.Policy policy =
                properties.getPolicy(operation);


        // ==========================================
        // EXECUTE REDIS TOKEN BUCKET
        // ==========================================

        RateLimitResult result;

        try {

            result = rateLimitService.tryConsume(
                    userId,
                    operation.getKey(),
                    policy.getCapacity(),
                    policy.getRefillPerMinute()
            );

        } catch (DataAccessException ex) {

            log.warn(
                    "Rate limiter Redis failure. "
                    + "Operation: {}, Policy: {}, Error: {}",
                    operation,
                    policy.getFailurePolicy(),
                    ex.getClass().getSimpleName()
            );

            if (policy.getFailurePolicy()
                    == RateLimitFailurePolicy.FAIL_OPEN) {

                filterChain.doFilter(request, response);

                return;
            }

            writeUnavailableResponse(response);

            return;

        } catch (IllegalStateException ex) {

            log.error(
                    "Invalid rate limiter state. "
                    + "Operation: {}",
                    operation
            );

            writeUnavailableResponse(response);

            return;
        }


        // ==========================================
        // RATE LIMIT EXCEEDED
        // ==========================================

        if (!result.allowed()) {

            writeRateLimitResponse(
                    response,
                    result,
                    policy.getCapacity()
            );

            return;
        }

        // ==========================================
        // CONTINUE NORMAL REQUEST PROCESSING
        // ==========================================

        response.setHeader(
                "X-RateLimit-Limit",
                String.valueOf(policy.getCapacity())
        );

        response.setHeader(
                "X-RateLimit-Remaining",
                String.valueOf(
                        result.remainingTokens()
                )
        );

        filterChain.doFilter(request, response);
    }


    // ==========================================
    // HTTP 429 RESPONSE
    // ==========================================

    private void writeRateLimitResponse(
            HttpServletResponse response,
            RateLimitResult result,
            int capacity)

            throws IOException {

        response.setStatus(429);

        response.setContentType(
                "application/problem+json"
        );

        response.setCharacterEncoding("UTF-8");

        response.setHeader(
                "Retry-After",
                String.valueOf(result.retryAfterSeconds())
        );

        response.setHeader(
                "X-RateLimit-Limit",
                String.valueOf(capacity)
        );

        response.setHeader(
                "X-RateLimit-Remaining",
                String.valueOf(result.remainingTokens())
        );

        response.setHeader(
                "Cache-Control",
                "no-store"
        );

        response.getWriter().write(
                """
                {
                    "title": "Too Many Requests",
                    "status": 429,
                    "detail": "API rate limit exceeded",
                    "code": "RATE_LIMIT_EXCEEDED"
                }
                """
        );
    }


    // ==========================================
    // HTTP 503 RESPONSE
    // ==========================================

    private void writeUnavailableResponse(
            HttpServletResponse response)

            throws IOException {

        response.setStatus(503);

        response.setContentType(
                "application/problem+json"
        );

        response.setCharacterEncoding("UTF-8");

        response.setHeader(
                "Cache-Control",
                "no-store"
        );

        response.getWriter().write(
                """
                {
                    "title": "Service Unavailable",
                    "status": 503,
                    "detail": "Rate limiting service is unavailable",
                    "code": "RATE_LIMIT_SERVICE_UNAVAILABLE"
                }
                """
        );
    }
}
