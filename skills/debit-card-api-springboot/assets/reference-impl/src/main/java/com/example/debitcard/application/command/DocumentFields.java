package com.example.debitcard.application.command;

/** The three document fields every document step sends back (spec naming conventions). */
public interface DocumentFields {
    String documentId();

    String documentVersion();

    String documentDigest();
}
