package com.example.merchant.application;

import java.util.Set;

/** Who is calling, independent of Spring Security types. */
public record Actor(String id, Set<String> roles) {
    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    public boolean hasAnyRole(Set<String> wanted) {
        return wanted.stream().anyMatch(roles::contains);
    }
}
