package com.pbcs.cardservice.ratelimit.filter;

import static org.mockito.Mockito.*;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.springframework.test.context.ActiveProfiles;

import org.junit.jupiter.api.BeforeEach;

import org.junit.jupiter.api.Test;

import org.springframework.web.bind.annotation.GetMapping;

import org.springframework.web.bind.annotation.PostMapping;

import org.springframework.web.bind.annotation.RestController;

import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;

import org.springframework.context.annotation.Import;

import org.springframework.dao.DataAccessResourceFailureException;

import org.springframework.security.core.authority.SimpleGrantedAuthority;

import org.springframework.security.oauth2.jwt.JwtDecoder;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

import org.springframework.test.web.servlet.MockMvc;

import com.pbcs.cardservice.security.SecurityConfig;

import com.pbcs.cardservice.ratelimit.config.RateLimitProperties;

import com.pbcs.cardservice.ratelimit.dto.RateLimitResult;

import com.pbcs.cardservice.ratelimit.enums.RateLimitOperation;

import com.pbcs.cardservice.ratelimit.enums.RateLimitFailurePolicy;

import com.pbcs.cardservice.ratelimit.service.RedisRateLimitService;

import com.pbcs.cardservice.ratelimit.util.RateLimitOperationResolver;

@WebMvcTest(

        controllers = RateLimitFilterTest.ProbeController.class

)

@Import({

        SecurityConfig.class,

        RateLimitOperationResolver.class,

        RateLimitFilterTest.ProbeController.class

})

@ActiveProfiles("test")

class RateLimitFilterTest {

    private static final String USER_ID = "test-user";

    private static final String RELOAD_URL =

            "/api/v1/cards/123/reload";

    private static final String LIST_URL =

            "/api/v1/cards";

    @Autowired

    private MockMvc mockMvc;

    @MockitoBean

    private JwtDecoder jwtDecoder;

    @MockitoBean

    private RateLimitProperties rateLimitProperties;

    @MockitoBean

    private RedisRateLimitService rateLimitService;

    @MockitoBean

    private ProbeService probeService;

    // ==========================================

    // CONFIGURE RATE LIMITING POLICIES

    // ==========================================

    @BeforeEach

    void setUp() {

        when(rateLimitProperties.isEnabled())

                .thenReturn(true);

        // Reload policy: FAIL_CLOSED

        RateLimitProperties.Policy reloadPolicy =

                new RateLimitProperties.Policy();

        reloadPolicy.setCapacity(10);

        reloadPolicy.setRefillPerMinute(10);

        reloadPolicy.setFailurePolicy(

                RateLimitFailurePolicy.FAIL_CLOSED

        );

        when(rateLimitProperties.getPolicy(

                RateLimitOperation.RELOAD

        )).thenReturn(reloadPolicy);

        // List cards policy: FAIL_OPEN

        RateLimitProperties.Policy listPolicy =

                new RateLimitProperties.Policy();

        listPolicy.setCapacity(60);

        listPolicy.setRefillPerMinute(60);

        listPolicy.setFailurePolicy(

                RateLimitFailurePolicy.FAIL_OPEN

        );

        when(rateLimitProperties.getPolicy(

                RateLimitOperation.LIST_CARDS

        )).thenReturn(listPolicy);

    }

    // ==========================================

    // TEST 1: ALLOW REQUEST WITH AVAILABLE TOKEN

    // ==========================================

    @Test

    void shouldAllowRequestWhenTokenAvailable()

            throws Exception {

        when(rateLimitService.tryConsume(

                USER_ID, "reload", 10, 10

        )).thenReturn(

                new RateLimitResult(true, 9, 0)

        );

        mockMvc.perform(

                post(RELOAD_URL)

                    .with(jwt()

                        .jwt(token -> token.subject(USER_ID))

                        .authorities(

                            new SimpleGrantedAuthority(

                                "SCOPE_cards.reload"

                            )

                        )

                    )

        )

        .andExpect(status().isOk())

        .andExpect(header().string(

                "X-RateLimit-Limit", "10"

        ))

        .andExpect(header().string(

                "X-RateLimit-Remaining", "9"

        ))

        .andExpect(header().doesNotExist(

                "Retry-After"

        ));

        verify(probeService).reload();

        verify(rateLimitService).tryConsume(

                USER_ID, "reload", 10, 10

        );

    }

    // ==========================================

    // TEST 2: REJECT EXCESSIVE REQUESTS

    // ==========================================

    @Test

    void shouldReturn429WhenRateLimitExceeded()

            throws Exception {

        when(rateLimitService.tryConsume(

                USER_ID, "reload", 10, 10

        )).thenReturn(

                new RateLimitResult(false, 0, 6)

        );

        mockMvc.perform(

                post(RELOAD_URL)

                    .with(jwt()

                        .jwt(token -> token.subject(USER_ID))

                        .authorities(

                            new SimpleGrantedAuthority(

                                "SCOPE_cards.reload"

                            )

                        )

                    )

        )

        .andExpect(status().isTooManyRequests())

        .andExpect(content().contentTypeCompatibleWith(

                "application/problem+json"

        ))

        .andExpect(header().string(

                "Retry-After", "6"

        ))

        .andExpect(header().string(

                "X-RateLimit-Limit", "10"

        ))

        .andExpect(header().string(

                "X-RateLimit-Remaining", "0"

        ))

        .andExpect(header().string(

                "Cache-Control", "no-store"

        ))

        .andExpect(jsonPath("$.status").value(429))

        .andExpect(jsonPath("$.code")

                .value("RATE_LIMIT_EXCEEDED"));

        verifyNoInteractions(probeService);

    }

    // ==========================================

    // TEST 3: MISSING JWT

    // ==========================================

    @Test

    void shouldRejectUnauthenticatedRequest()

            throws Exception {

        mockMvc.perform(post(RELOAD_URL))

                .andExpect(status().isUnauthorized());

        verifyNoInteractions(rateLimitService);

        verifyNoInteractions(probeService);

    }

    // ==========================================

    // TEST 4: MISSING REQUIRED SCOPE

    // ==========================================

    @Test

    void shouldRejectUnauthorizedScope()

            throws Exception {

        mockMvc.perform(

                post(RELOAD_URL)

                    .with(jwt()

                        .jwt(token -> token.subject(USER_ID))

                        .authorities(

                            new SimpleGrantedAuthority(

                                "SCOPE_cards.read"

                            )

                        )

                    )

        )

        .andExpect(status().isForbidden());

        verifyNoInteractions(rateLimitService);

        verifyNoInteractions(probeService);

    }

    // ==========================================

    // TEST 5: REDIS FAILURE - FAIL CLOSED

    // ==========================================

    @Test

    void shouldFailClosedForFinancialOperations()

            throws Exception {

        when(rateLimitService.tryConsume(

                USER_ID, "reload", 10, 10

        )).thenThrow(

                new DataAccessResourceFailureException(

                        "Redis unavailable"

                )

        );

        mockMvc.perform(

                post(RELOAD_URL)

                    .with(jwt()

                        .jwt(token -> token.subject(USER_ID))

                        .authorities(

                            new SimpleGrantedAuthority(

                                "SCOPE_cards.reload"

                            )

                        )

                    )

        )

        .andExpect(status().isServiceUnavailable())

        .andExpect(jsonPath("$.status").value(503))

        .andExpect(jsonPath("$.code").value(

                "RATE_LIMIT_SERVICE_UNAVAILABLE"

        ));

        verifyNoInteractions(probeService);

    }

    // ==========================================

    // TEST 6: REDIS FAILURE - FAIL OPEN

    // ==========================================

    @Test

    void shouldFailOpenForReadOperations()

            throws Exception {

        when(rateLimitService.tryConsume(

                USER_ID, "list-cards", 60, 60

        )).thenThrow(

                new DataAccessResourceFailureException(

                        "Redis unavailable"

                )

        );

        mockMvc.perform(

                get(LIST_URL)

                    .with(jwt()

                        .jwt(token -> token.subject(USER_ID))

                        .authorities(

                            new SimpleGrantedAuthority(

                                "SCOPE_cards.read"

                            )

                        )

                    )

        )

        .andExpect(status().isOk());

        verify(probeService).listCards();

    }

    // ==========================================

    // TEST 7: INVALID RATE LIMITER RESPONSE

    // ==========================================

    @Test

    void shouldRejectInvalidRateLimiterState()

            throws Exception {

        when(rateLimitService.tryConsume(

                USER_ID, "reload", 10, 10

        )).thenThrow(

                new IllegalStateException(

                        "Invalid Redis response"

                )

        );

        mockMvc.perform(

                post(RELOAD_URL)

                    .with(jwt()

                        .jwt(token -> token.subject(USER_ID))

                        .authorities(

                            new SimpleGrantedAuthority(

                                "SCOPE_cards.reload"

                            )

                        )

                    )

        )

        .andExpect(status().isServiceUnavailable());

        verifyNoInteractions(probeService);

    }

    // ==========================================

    // TEST 8: RATE LIMITING DISABLED

    // ==========================================

    @Test

    void shouldBypassRateLimiterWhenDisabled()

            throws Exception {

        when(rateLimitProperties.isEnabled())

                .thenReturn(false);

        mockMvc.perform(

                post(RELOAD_URL)

                    .with(jwt()

                        .jwt(token -> token.subject(USER_ID))

                        .authorities(

                            new SimpleGrantedAuthority(

                                "SCOPE_cards.reload"

                            )

                        )

                    )

        )

        .andExpect(status().isOk());

        verifyNoInteractions(rateLimitService);

        verify(probeService).reload();

    }

    // ==========================================

    // ISOLATED TEST SERVICE

    // ==========================================

    interface ProbeService {

        void reload();

        void listCards();

    }

    // ==========================================

    // ISOLATED TEST CONTROLLER

    // ==========================================

    @RestController

    public static class ProbeController {

        private final ProbeService probeService;

        public ProbeController(

                ProbeService probeService) {

            this.probeService = probeService;

        }

        @PostMapping("/api/v1/cards/{cardReference}/reload")

        public String reload() {

            probeService.reload();

            return "Reload successful";

        }

        @GetMapping("/api/v1/cards")

        public String listCards() {

            probeService.listCards();

            return "Cards retrieved";

        }

    }
}
