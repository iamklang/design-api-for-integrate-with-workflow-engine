package com.example.merchant.application.handler;

import com.example.merchant.application.ActionHandler;
import com.example.merchant.application.Actor;
import com.example.merchant.application.Roles;
import com.example.merchant.application.command.WithdrawData;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class WithdrawHandler implements ActionHandler<WithdrawData> {

    public ActionType action() { return ActionType.WITHDRAW; }
    public Class<WithdrawData> dataType() { return WithdrawData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.MERCHANT); }

    public Map<String, Object> handle(MerchantOnboarding onboarding, WithdrawData d, Actor actor) {
        onboarding.withdraw(d.reason());
        return Map.of();
    }
}
