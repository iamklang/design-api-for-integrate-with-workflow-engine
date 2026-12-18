package com.bank.cards.application;

/** 403 forbidden-action. */
public class ActionForbiddenException extends RuntimeException {
    public ActionForbiddenException(String action) {
        super("Your role may not perform " + action + ".");
    }
}
