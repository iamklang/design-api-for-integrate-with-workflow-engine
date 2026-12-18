package com.example.debitcard.domain;

/** Spec `StepEvidence`: recorded by the server, never taken from the client. */
public record Evidence(String channel, String actor, String requestId) {
}
