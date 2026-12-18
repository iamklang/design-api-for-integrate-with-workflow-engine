package com.example.debitcard.application;

/** The token's OAuth client is not a known channel: treated as an invalid token (401). */
public class UnknownClientException extends RuntimeException {
    public UnknownClientException() {
        super("The access token was issued to a client this API does not know.");
    }
}
