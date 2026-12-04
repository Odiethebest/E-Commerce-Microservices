package com.example.shoppingcart.external;

public interface PaymentAuthorizer {

    enum Result {
        APPROVED,
        DECLINED,
        INVALID_FORMAT,
        /** The authorizer already holds the idempotency key for a payment with another card. */
        KEY_REUSED
    }

    /**
     * Authorizes a payment. Calls with the same {@code idempotencyKey} and card number are one
     * payment: the authorizer decides it once and answers every call with that decision, so a
     * retry never charges twice.
     */
    Result authorize(String creditCardNumber, String idempotencyKey);
}
