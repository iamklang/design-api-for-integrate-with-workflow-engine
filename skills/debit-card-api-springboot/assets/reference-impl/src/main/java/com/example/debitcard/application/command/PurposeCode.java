package com.example.debitcard.application.command;

/** Purposes the server knows. The response enum is extensible; a request may only use known values. */
public enum PurposeCode {
    CARD_ISSUANCE, MARKETING, THIRD_PARTY_SHARING;

    /** Purposes that must be granted to continue (the rest are optional). */
    public boolean required() {
        return this == CARD_ISSUANCE;
    }
}
