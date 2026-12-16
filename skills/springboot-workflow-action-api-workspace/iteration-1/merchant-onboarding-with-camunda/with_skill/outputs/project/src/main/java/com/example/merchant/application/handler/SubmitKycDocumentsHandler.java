package com.example.merchant.application.handler;

import com.example.merchant.application.ActionHandler;
import com.example.merchant.application.Actor;
import com.example.merchant.application.Roles;
import com.example.merchant.application.command.KycDocumentsData;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class SubmitKycDocumentsHandler implements ActionHandler<KycDocumentsData> {

    public ActionType action() { return ActionType.SUBMIT_KYC_DOCUMENTS; }
    public Class<KycDocumentsData> dataType() { return KycDocumentsData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.MERCHANT); }

    public Map<String, Object> handle(MerchantOnboarding onboarding, KycDocumentsData d, Actor actor) {
        onboarding.submitKycDocuments(d.documentIds());
        return Map.of();
    }
}
