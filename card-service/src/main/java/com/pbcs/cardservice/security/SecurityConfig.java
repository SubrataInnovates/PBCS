
package com.pbcs.cardservice.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

import jakarta.servlet.DispatcherType;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http) throws Exception {

        http

            // Disable CSRF for bearer-token REST APIs
            .csrf(AbstractHttpConfigurer::disable)

            // Disable session-based authentication
            .sessionManagement(session ->
                session.sessionCreationPolicy(
                    SessionCreationPolicy.STATELESS
                )
            )

            // Disable unnecessary authentication mechanisms
            .formLogin(AbstractHttpConfigurer::disable)

            .httpBasic(AbstractHttpConfigurer::disable)

            .logout(AbstractHttpConfigurer::disable)

            .requestCache(AbstractHttpConfigurer::disable)

            // Configure endpoint authorization
            .authorizeHttpRequests(auth -> auth

                .dispatcherTypeMatchers(
                    DispatcherType.ERROR
                ).permitAll()

                .requestMatchers(
                    HttpMethod.GET,
                    "/actuator/health"
                ).permitAll()

                .requestMatchers(
                    HttpMethod.GET,
                    "/api/v1/cards"
                ).hasAuthority("SCOPE_cards.read")

                .requestMatchers(
                    HttpMethod.POST,
                    "/api/v1/cards"
                ).hasAuthority("SCOPE_cards.create")
                .requestMatchers(
                	    HttpMethod.POST,
                	    "/api/v1/cards/*/reload"
                	).hasAuthority("SCOPE_cards.reload")

                	.requestMatchers(
                	    HttpMethod.POST,
                	    "/api/v1/cards/*/debit"
                	).hasAuthority("SCOPE_cards.debit")
                	.requestMatchers(
                		    HttpMethod.GET,
                		    "/api/v1/cards/*/transactions",
                		    "/api/v1/cards/*/transactions/cursor",
                		    "/api/v1/transactions/*"
                		).hasAuthority("SCOPE_cards.transactions.read")
                	.requestMatchers(
                	        HttpMethod.POST,
                	        "/api/v1/cards/*/activation/otp"
                	)
                	.hasAuthority("SCOPE_cards.activate")

                	.requestMatchers(
                	        HttpMethod.POST,
                	        "/api/v1/cards/*/activate"
                	)
                	.hasAuthority("SCOPE_cards.activate")
                	.requestMatchers(
                	        HttpMethod.POST,
                	        "/api/v1/cards/*/deactivation/otp"
                	)
                	.hasAuthority("SCOPE_cards.deactivate")

                	.requestMatchers(
                	        HttpMethod.POST,
                	        "/api/v1/cards/*/deactivate"
                	)
                	.hasAuthority("SCOPE_cards.deactivate")

                .anyRequest().denyAll()
            )

            // Enable JWT authentication
            .oauth2ResourceServer(oauth2 ->
                oauth2.jwt(Customizer.withDefaults())
            );

        return http.build();
    }
}
