package com.example.debitcard.application.port;

/** Core banking lookup: does this account belong to this customer? */
public interface AccountDirectory {
    boolean isOwnedBy(String customerId, String accountNumber);
}
