package com.example.merchant.api;

public class PreconditionRequiredException extends RuntimeException {
    public PreconditionRequiredException() {
        super("This request requires an If-Match header with the ETag from your last GET");
    }
}
