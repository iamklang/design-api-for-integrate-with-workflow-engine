package com.example.onboarding.api;

import com.example.onboarding.domain.ActionForbiddenException;
import com.example.onboarding.domain.ApplicationNotFoundException;
import com.example.onboarding.domain.OnboardingApplication;
import com.example.onboarding.domain.OnboardingApplicationRepository;
import com.example.onboarding.domain.OnboardingRejected;
import com.example.onboarding.domain.OnboardingSubmitted;
import com.example.onboarding.domain.Role;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class OnboardingService {

    private final OnboardingApplicationRepository repository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public OnboardingService(OnboardingApplicationRepository repository, ApplicationEventPublisher events, Clock clock) {
        this.repository = repository;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public ApplicationResponse open(Actor actor) {
        if (!actor.has(Role.MERCHANT)) {
            throw new ActionForbiddenException("Only MERCHANT can open an onboarding application");
        }
        OnboardingApplication app = repository.save(OnboardingApplication.open(actor.username(), clock.instant()));
        return ApplicationResponse.from(app, Role.MERCHANT);
    }

    @Transactional(readOnly = true)
    public ApplicationResponse get(UUID id, Actor actor) {
        return ApplicationResponse.from(load(id, actor), actor.primaryRole());
    }

    /**
     * Applies one action. State change and outgoing event are committed atomically (Spring Modulith
     * event publication registry), so Camunda is notified if and only if the transition was persisted.
     */
    @Transactional
    public ApplicationResponse perform(UUID id, ActionRequest request, Actor actor) {
        Role required = request.type().requiredRole();
        if (!actor.has(required)) {
            throw new ActionForbiddenException("Action " + request.type() + " requires role " + required);
        }
        OnboardingApplication app = load(id, actor);
        Instant now = clock.instant();

        switch (request) {
            case ActionRequest.BusinessInfo a ->
                    app.provideBusinessInfo(a.businessName().strip(), a.registrationNumber(), now);
            case ActionRequest.BankAccount a -> app.provideBankAccount(a.bankCode(), a.accountNumber(), now);
            case ActionRequest.KycDocuments a ->
                    app.provideKycDocuments(a.documentIds().stream().map(String::strip).toList(), now);
            case ActionRequest.Submit a -> {
                app.submit(Boolean.TRUE.equals(a.termsAccepted()), now);
                events.publishEvent(new OnboardingSubmitted(app.getId(), app.getMerchantId(), now));
            }
            case ActionRequest.Withdraw a -> app.withdraw(now);
            case ActionRequest.Reject a -> {
                String reason = a.reason().strip();
                app.reject(actor.username(), reason, now);
                events.publishEvent(new OnboardingRejected(app.getId(), app.getMerchantId(), actor.username(), reason, now));
            }
        }
        // flush inside the transaction so an optimistic-lock conflict surfaces here and maps to 409
        repository.saveAndFlush(app);
        return ApplicationResponse.from(app, actor.primaryRole());
    }

    private OnboardingApplication load(UUID id, Actor actor) {
        if (actor.has(Role.REVIEWER)) {
            return repository.findById(id).orElseThrow(() -> new ApplicationNotFoundException(id));
        }
        // merchants only ever see their own applications; others look like 404 (no existence leak)
        return repository.findByIdAndMerchantId(id, actor.username())
                .orElseThrow(() -> new ApplicationNotFoundException(id));
    }
}
