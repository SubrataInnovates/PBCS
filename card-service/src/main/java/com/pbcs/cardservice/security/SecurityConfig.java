
package com.pbcs.cardservice.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;

import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

import com.pbcs.cardservice.ratelimit.config.RateLimitProperties;
import com.pbcs.cardservice.ratelimit.filter.RateLimitFilter;
import com.pbcs.cardservice.ratelimit.service.RedisRateLimitService;
import com.pbcs.cardservice.ratelimit.util.RateLimitOperationResolver;

import jakarta.servlet.DispatcherType;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            RateLimitProperties rateLimitProperties,
            RedisRateLimitService rateLimitService,
            RateLimitOperationResolver operationResolver)

            throws Exception {


        // Create filter directly to avoid automatic
        // servlet container registration

        RateLimitFilter rateLimitFilter =
                new RateLimitFilter(
                        rateLimitService,
                        rateLimitProperties,
                        operationResolver
                );


        http

            // ======================================
            // STATELESS REST API SECURITY
            // ======================================

            .csrf(csrf -> csrf.disable())

            .sessionManagement(session ->
                session.sessionCreationPolicy(
                    SessionCreationPolicy.STATELESS
                )
            )

            .formLogin(form -> form.disable())

            .httpBasic(basic -> basic.disable())

            .logout(logout -> logout.disable())

            .requestCache(cache -> cache.disable())


            // ======================================
            // ENDPOINT AUTHORIZATION
            // ======================================

            .authorizeHttpRequests(auth -> auth

                .dispatcherTypeMatchers(
                        DispatcherType.ERROR
                ).permitAll()


                // HEALTH ENDPOINT

                .requestMatchers(
                        HttpMethod.GET,
                        "/actuator/health"
                ).permitAll()


                // CARD CREATION

                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/cards"
                ).hasAuthority("SCOPE_cards.create")


                // LIST CARDS

                .requestMatchers(
                        HttpMethod.GET,
                        "/api/v1/cards"
                ).hasAuthority("SCOPE_cards.read")


                // RELOAD CARD

                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/cards/*/reload"
                ).hasAuthority("SCOPE_cards.reload")


                // DEBIT CARD

                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/cards/*/debit"
                ).hasAuthority("SCOPE_cards.debit")


                // TRANSACTION HISTORY

                .requestMatchers(
                        HttpMethod.GET,
                        "/api/v1/cards/*/transactions",
                        "/api/v1/cards/*/transactions/cursor",
                        "/api/v1/transactions/*"
                ).hasAuthority(
                        "SCOPE_cards.transactions.read"
                )


                // CARD ACTIVATION

                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/cards/*/activation/otp",
                        "/api/v1/cards/*/activate"
                ).hasAuthority("SCOPE_cards.activate")


                // CARD DEACTIVATION

                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/cards/*/deactivation/otp",
                        "/api/v1/cards/*/deactivate"
                ).hasAuthority("SCOPE_cards.deactivate")


                // SECURE CARD DETAILS

                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/cards/*/details/otp",
                        "/api/v1/cards/*/details/verify"
                ).hasAuthority(
                        "SCOPE_cards.details.read"
                )


                // CARD RECOVERY

                .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/cards/*/unblock/otp",
                        "/api/v1/cards/*/unblock"
                ).hasAuthority("SCOPE_cards.unblock")


                // DENY ALL OTHER REQUESTS

                .anyRequest().denyAll()
            )


            // ======================================
            // JWT AUTHENTICATION
            // ======================================

            .oauth2ResourceServer(oauth2 ->
                oauth2.jwt(Customizer.withDefaults())
            )


            // ======================================
            // REGISTER RATE LIMITING FILTER
            // ======================================

            .addFilterAfter(
                    rateLimitFilter,
                    AuthorizationFilter.class
            );


        return http.build();
    }
}
