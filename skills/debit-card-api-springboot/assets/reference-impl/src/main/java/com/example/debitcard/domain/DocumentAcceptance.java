package com.example.debitcard.domain;

/** The document the customer accepted: id, version and the SHA-256 of the exact bytes shown. */
public record DocumentAcceptance(String documentId, String documentVersion, String documentDigest) {
}
