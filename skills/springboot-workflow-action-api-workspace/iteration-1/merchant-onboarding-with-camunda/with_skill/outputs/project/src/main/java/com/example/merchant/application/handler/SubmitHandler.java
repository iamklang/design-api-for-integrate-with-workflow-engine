package com.example.merchant.application.handler;

import com.example.merchant.application.ActionHandler;
import com.example.merchant.application.Actor;
import com.example.merchant.application.Roles;
import com.example.merchant.application.command.SubmitData;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Set;

@Component
class SubmitHandler implements ActionHandler<SubmitData> {
    private final Clock clock;

    SubmitHandler(Clock clock) {
        this.clock = clock;
    }

    public ActionType action() { return ActionType.SUBMIT; }
    public Class<SubmitData> dataType() { return SubmitData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.MERCHANT); }

    public Map<String, Object> handle(MerchantOnboarding onboarding, SubmitData d, Actor actor) {
        onboarding.submit(clock.instant());
        // only what the process needs to route; bank account and documents stay in the API database
        return Map.of("onboardingId", onboarding.getId().toString(),
                "merchantId", onboarding.getMerchantId(),
                "kycDocumentCount", onboarding.getKycDocumentIds().size());
    }
}
