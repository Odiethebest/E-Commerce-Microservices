package com.example.shoppingcart.external;

public interface PaymentAuthorizer {

    enum Result {
        APPROVED,
        DECLINED,
        INVALID_FORMAT
    }

    Result authorize(String creditCardNumber);
}
