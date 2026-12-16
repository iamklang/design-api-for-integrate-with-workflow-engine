package com.example.loan.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * URL rules can only see the path, so with Option B every action shares one rule here.
 * The per-action rule lives in ActionHandler.allowedRoles(), checked after the body is parsed.
 * Demo uses HTTP Basic; production would use oauth2ResourceServer(jwt).
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/loan-applications").hasRole("APPLICANT")
                        .requestMatchers(HttpMethod.GET, "/loan-applications/*").hasAnyRole("APPLICANT", "OFFICER")
                        .requestMatchers(HttpMethod.POST, "/loan-applications/*/actions").hasAnyRole("APPLICANT", "OFFICER")
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .anyRequest().denyAll())
                .httpBasic(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }
}
