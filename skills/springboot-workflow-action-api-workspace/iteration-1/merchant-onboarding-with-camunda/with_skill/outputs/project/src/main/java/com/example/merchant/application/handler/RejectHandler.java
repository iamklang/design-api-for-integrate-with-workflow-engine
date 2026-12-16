package com.example.merchant.application.handler;

import com.example.merchant.application.ActionHandler;
import com.example.merchant.application.Actor;
import com.example.merchant.application.Roles;
import com.example.merchant.application.command.RejectData;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Set;

@Component
class RejectHandler implements ActionHandler<RejectData> {
    private final Clock clock;

    RejectHandler(Clock clock) {
        this.clock = clock;
    }

    public ActionType action() { return ActionType.REJECT; }
    public Class<RejectData> dataType() { return RejectData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.REVIEWER); }

    public Map<String, Object> handle(MerchantOnboarding onboarding, RejectData d, Actor actor) {
        onboarding.reject(actor.id(), d.reason(), clock.instant());
        return Map.of("rejectedBy", actor.id(), "rejectReason", d.reason());
    }
}
