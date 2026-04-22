package com.cs6650.creditcard.controller;

import com.cs6650.creditcard.api.ApiError;
import com.cs6650.creditcard.api.RequestTracingFilter;
import com.cs6650.creditcard.dto.CreditCardRequest;
import com.cs6650.creditcard.dto.CreditCardResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.Random;

@RestController
@RequestMapping("/credit-card-authorizer")
public class CreditCardController {

    private static final Logger logger = LoggerFactory.getLogger(CreditCardController.class);
    private final Random random = new Random();

    @Value("${app.credit-card.approval-rate:${creditcard.authorization.approval-rate:0.9}}")
    private double approvalRate;

    /**
     * Credit card authorization endpoint
     *
     * @param request Credit card authorization request
     * @return 200 if authorized (90%), 402 if declined (10%), 400 if invalid format
     */
    @PostMapping("/authorize")
    public ResponseEntity<Object> authorize(@Valid @RequestBody CreditCardRequest request) {
        String creditCardNumber = request.getCredit_card_number();

        logger.info("event=authorize_request card={}", maskCreditCard(creditCardNumber));

        // Generate random decision: 90% approval, 10% decline
        boolean isApproved = random.nextDouble() < approvalRate;

        if (isApproved) {
            logger.info("event=authorize_result result=approved card={}", maskCreditCard(creditCardNumber));
            CreditCardResponse response = new CreditCardResponse("Authorized");
            return ResponseEntity.ok(response);
        } else {
            logger.warn("event=authorize_result result=declined card={}", maskCreditCard(creditCardNumber));
            ApiError error = new ApiError("DECLINED", "Payment declined", null, MDC.get(RequestTracingFilter.TRACE_ID), OffsetDateTime.now());
            return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED).body(error);
        }
    }

    /**
     * Mask credit card number for logging (show only last 4 digits)
     */
    private String maskCreditCard(String creditCardNumber) {
        if (creditCardNumber == null || creditCardNumber.length() < 4) {
            return "****";
        }
        return "****-****-****-" + creditCardNumber.substring(creditCardNumber.length() - 4);
    }
}
