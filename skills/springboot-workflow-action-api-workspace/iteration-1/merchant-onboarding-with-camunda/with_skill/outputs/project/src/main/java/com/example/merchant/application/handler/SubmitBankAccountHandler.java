package com.example.merchant.application.handler;

import com.example.merchant.application.ActionHandler;
import com.example.merchant.application.Actor;
import com.example.merchant.application.Roles;
import com.example.merchant.application.command.BankAccountData;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class SubmitBankAccountHandler implements ActionHandler<BankAccountData> {

    public ActionType action() { return ActionType.SUBMIT_BANK_ACCOUNT; }
    public Class<BankAccountData> dataType() { return BankAccountData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.MERCHANT); }

    public Map<String, Object> handle(MerchantOnboarding onboarding, BankAccountData d, Actor actor) {
        onboarding.submitBankAccount(d.bankCode(), d.accountNumber());
        return Map.of();
    }
}
