package com.example.merchant.application;

import com.example.merchant.application.MerchantOnboardingView.BankAccount;
import com.example.merchant.application.MerchantOnboardingView.BusinessInfo;
import com.example.merchant.application.MerchantOnboardingView.Rejection;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;
import org.springframework.stereotype.Component;

import java.util.List;

/** allowedActions = transitions open in the current status AND permitted for this actor. */
@Component
public class MerchantOnboardingViewAssembler {

    private final ActionHandlerRegistry registry;

    public MerchantOnboardingViewAssembler(ActionHandlerRegistry registry) {
        this.registry = registry;
    }

    public MerchantOnboardingView toView(MerchantOnboarding o, Actor actor) {
        String href = "/merchant-onboardings/" + o.getId() + "/actions";
        List<AllowedAction> allowed = o.availableActions().stream()
                .filter(a -> actor.hasAnyRole(registry.get(a).allowedRoles()))
                .map(ActionType::name)
                .map(name -> new AllowedAction(name, "POST", href))
                .toList();
        BusinessInfo business = o.getShopName() == null ? null
                : new BusinessInfo(o.getShopName(), o.getRegistrationNumber());
        BankAccount bank = o.getBankCode() == null ? null
                : new BankAccount(o.getBankCode(), mask(o.getAccountNumber()));
        Rejection rejection = o.getRejectReason() == null ? null
                : new Rejection(o.getRejectReason(), o.getRejectedBy(), o.getRejectedAt());
        return new MerchantOnboardingView(o.getId(), o.getStatus(), o.getVersion(), o.getMerchantId(),
                business, bank, o.getKycDocumentIds(), o.getSubmittedAt(), rejection, allowed);
    }

    static String mask(String accountNumber) {
        if (accountNumber == null) {
            return null;
        }
        int keep = Math.min(4, accountNumber.length());
        return "*".repeat(accountNumber.length() - keep) + accountNumber.substring(accountNumber.length() - keep);
    }
}
