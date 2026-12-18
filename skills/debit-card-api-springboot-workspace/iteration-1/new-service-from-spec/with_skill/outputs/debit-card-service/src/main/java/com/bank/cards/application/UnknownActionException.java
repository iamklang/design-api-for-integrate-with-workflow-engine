package com.bank.cards.application;

/** 400 unknown-action. */
public class UnknownActionException extends RuntimeException {
    public UnknownActionException(String action) {
        super("Action \"" + action + "\" does not exist.");
    }
}
