package com.example.onboarding.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Stateless API security. Coarse URL rules here; per-action role and ownership rules live in
 * {@code OnboardingService} because they depend on the request body and the application.
 *
 * <p>HTTP Basic + the demo users of the {@code local} profile ({@link LocalUsersConfig}) are for local runs only.
 * In real environments replace with {@code oauth2ResourceServer(jwt)} and map token claims to
 * ROLE_MERCHANT / ROLE_REVIEWER.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/onboarding-applications").hasRole("MERCHANT")
                        .requestMatchers("/api/onboarding-applications/**").hasAnyRole("MERCHANT", "REVIEWER")
                        .anyRequest().denyAll())
                .httpBasic(Customizer.withDefaults());
        return http.build();
    }
}
