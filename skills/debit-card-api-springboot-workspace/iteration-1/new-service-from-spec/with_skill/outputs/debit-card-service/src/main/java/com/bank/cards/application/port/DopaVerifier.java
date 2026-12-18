package com.bank.cards.application.port;

import com.bank.cards.domain.DopaResult;

import java.time.LocalDate;

/** DOPA online ID card check. Verify-only, no side effects. Inputs are personal data: never log them. */
public interface DopaVerifier {

    record DopaCheck(String citizenId, String laserCode, String firstNameTh, String lastNameTh, LocalDate dateOfBirth) {
        @Override
        public String toString() {
            return "DopaCheck[redacted]";
        }
    }

    /** referenceId may be null: whether DOPA returns one is not confirmed (spec). */
    record DopaOutcome(DopaResult result, String referenceId) {
    }

    DopaOutcome verify(DopaCheck check);
}
