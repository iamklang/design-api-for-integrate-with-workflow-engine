package com.example.onboarding.api;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

@RestController
@RequestMapping("/api/onboarding-applications")
public class OnboardingController {

    private final OnboardingService service;

    public OnboardingController(OnboardingService service) {
        this.service = service;
    }

    /** MERCHANT opens a new application (status DRAFT). */
    @PostMapping
    public ResponseEntity<ApplicationResponse> open(Authentication authentication) {
        ApplicationResponse created = service.open(Actor.from(authentication));
        return ResponseEntity
                .created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id()).toUri())
                .body(created);
    }

    @GetMapping("/{id}")
    public ApplicationResponse get(@PathVariable UUID id, Authentication authentication) {
        return service.get(id, Actor.from(authentication));
    }

    /** Single workflow endpoint: the {@code action} field in the body decides what happens. */
    @PostMapping("/{id}/actions")
    public ApplicationResponse act(@PathVariable UUID id,
                                   @Valid @RequestBody ActionRequest request,
                                   Authentication authentication) {
        return service.perform(id, request, Actor.from(authentication));
    }
}
