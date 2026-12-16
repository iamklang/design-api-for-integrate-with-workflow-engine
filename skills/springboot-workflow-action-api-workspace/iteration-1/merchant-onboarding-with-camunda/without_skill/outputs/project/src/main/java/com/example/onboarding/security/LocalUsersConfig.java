package com.example.onboarding.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

/** Demo users for {@code --spring.profiles.active=local}. Never enable this profile outside a laptop. */
@Configuration
@Profile("local")
class LocalUsersConfig {

    @Bean
    InMemoryUserDetailsManager localUsers(@Value("${onboarding.local-users.password:changeit}") String password) {
        return new InMemoryUserDetailsManager(
                User.withUsername("merchant-a").password("{noop}" + password).roles("MERCHANT").build(),
                User.withUsername("merchant-b").password("{noop}" + password).roles("MERCHANT").build(),
                User.withUsername("reviewer-1").password("{noop}" + password).roles("REVIEWER").build());
    }
}
