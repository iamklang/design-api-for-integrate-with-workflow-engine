package com.bank.cards.adapter.stub;

import com.bank.cards.application.port.AccountDirectory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Every account belongs to the caller except 0000000000 (tests and conformance only). */
@Component
@ConditionalOnProperty("debitcard.stubs.enabled")
class StubAccountDirectory implements AccountDirectory {
    @Override
    public boolean isOwnedBy(String customerId, String accountNumber) {
        return !accountNumber.equals("0000000000");
    }
}
