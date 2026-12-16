package com.example.onboarding.domain;

import java.util.UUID;

public class ApplicationNotFoundException extends RuntimeException {

    public ApplicationNotFoundException(UUID id) {
        super("Onboarding application " + id + " not found");
    }
}
