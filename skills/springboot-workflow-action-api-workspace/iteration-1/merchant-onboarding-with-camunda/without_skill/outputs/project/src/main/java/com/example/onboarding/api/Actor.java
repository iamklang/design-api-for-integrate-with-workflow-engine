package com.example.onboarding.api;

import com.example.onboarding.domain.Role;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import java.util.EnumSet;
import java.util.Set;

/** The authenticated caller, reduced to what the workflow needs. */
public record Actor(String username, Set<Role> roles) {

    public boolean has(Role role) {
        return roles.contains(role);
    }

    /** Role used for computing {@code allowedActions}; REVIEWER wins if a user somehow has both. */
    public Role primaryRole() {
        return has(Role.REVIEWER) ? Role.REVIEWER : Role.MERCHANT;
    }

    public static Actor from(Authentication authentication) {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            for (Role role : Role.values()) {
                if (("ROLE_" + role.name()).equals(authority.getAuthority())) {
                    roles.add(role);
                }
            }
        }
        return new Actor(authentication.getName(), roles);
    }
}
