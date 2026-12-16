package com.example.merchant.application.handler;

import com.example.merchant.application.ActionHandler;
import com.example.merchant.application.Actor;
import com.example.merchant.application.Roles;
import com.example.merchant.application.command.BusinessInfoData;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class SubmitBusinessInfoHandler implements ActionHandler<BusinessInfoData> {

    public ActionType action() { return ActionType.SUBMIT_BUSINESS_INFO; }
    public Class<BusinessInfoData> dataType() { return BusinessInfoData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.MERCHANT); }

    public Map<String, Object> handle(MerchantOnboarding onboarding, BusinessInfoData d, Actor actor) {
        onboarding.submitBusinessInfo(d.shopName(), d.registrationNumber());
        return Map.of();
    }
}
