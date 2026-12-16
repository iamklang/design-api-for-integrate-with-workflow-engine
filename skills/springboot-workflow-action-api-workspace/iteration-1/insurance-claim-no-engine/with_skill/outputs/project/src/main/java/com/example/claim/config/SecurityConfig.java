package com.example.claim.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * URL rules only see the path, so every action shares one rule here.
 * The per-action rule (CLAIMANT vs ADJUSTER) lives in ActionHandler.allowedRoles(), checked after the action is read.
 * Demo uses HTTP Basic; production would use oauth2ResourceServer(jwt) and map JWT roles to ROLE_*.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/claims").hasRole("CLAIMANT")
                        .requestMatchers(HttpMethod.GET, "/claims/*").hasAnyRole("CLAIMANT", "ADJUSTER")
                        .requestMatchers(HttpMethod.POST, "/claims/*/actions").hasAnyRole("CLAIMANT", "ADJUSTER")
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .anyRequest().denyAll())
                .httpBasic(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }
}
