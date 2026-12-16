package com.example.merchant.application;

public class ActionForbiddenException extends RuntimeException {
    public ActionForbiddenException(String action) {
        super("You are not allowed to perform " + action);
    }
}
