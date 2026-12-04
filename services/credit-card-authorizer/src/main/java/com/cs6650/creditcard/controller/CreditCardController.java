package com.cs6650.creditcard.controller;

import com.cs6650.creditcard.api.ApiError;
import com.cs6650.creditcard.api.RequestTracingFilter;
import com.cs6650.creditcard.dto.CreditCardRequest;
import com.cs6650.creditcard.dto.CreditCardResponse;
import com.cs6650.creditcard.service.ApprovalPolicy;
import com.cs6650.creditcard.service.IdempotencyStore;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;

@RestController
@RequestMapping("/credit-card-authorizer")
public class CreditCardController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 255;

    private static final Logger logger = LoggerFactory.getLogger(CreditCardController.class);

    private final ApprovalPolicy approvalPolicy;
    private final IdempotencyStore idempotencyStore;

    public CreditCardController(ApprovalPolicy approvalPolicy, IdempotencyStore idempotencyStore) {
        this.approvalPolicy = approvalPolicy;
        this.idempotencyStore = idempotencyStore;
    }

    /**
     * Credit card authorization endpoint.
     *
     * <p>200 if approved, 402 if declined (by {@link ApprovalPolicy}), 400 if the card format or
     * the {@code Idempotency-Key} is invalid. A request that repeats the key and card number of
     * an earlier one gets that request's decision again, marked {@code Idempotent-Replayed: true};
     * one that repeats the key with another card number gets 422.
     */
    @PostMapping("/authorize")
    public ResponseEntity<Object> authorize(
            @Valid @RequestBody CreditCardRequest request,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        String creditCardNumber = request.getCredit_card_number();
        if (idempotencyKey == null) {
            return respond(decide(creditCardNumber), false);
        }
        if (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            return error(HttpStatus.BAD_REQUEST, "INVALID_FORMAT",
                    "Idempotency-Key must be 1 to " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }

        IdempotencyStore.Decision decision;
        try {
            decision = idempotencyStore.decide(idempotencyKey, fingerprint(creditCardNumber),
                    () -> decide(creditCardNumber));
        } catch (IdempotencyStore.KeyReusedException ex) {
            logger.warn("event=authorize_rejected reason=idempotency_key_reused card={}", maskCreditCard(creditCardNumber));
            return error(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_KEY_REUSED", ex.getMessage());
        }
        if (decision.replayed()) {
            logger.info("event=authorize_replay result={} card={}",
                    decision.approved() ? "approved" : "declined", maskCreditCard(creditCardNumber));
        }
        return respond(decision.approved(), decision.replayed());
    }

    private boolean decide(String creditCardNumber) {
        logger.info("event=authorize_request card={}", maskCreditCard(creditCardNumber));
        boolean approved = approvalPolicy.approve();
        if (approved) {
            logger.info("event=authorize_result result=approved card={}", maskCreditCard(creditCardNumber));
        } else {
            logger.warn("event=authorize_result result=declined card={}", maskCreditCard(creditCardNumber));
        }
        return approved;
    }

    private static ResponseEntity<Object> respond(boolean approved, boolean replayed) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(approved ? HttpStatus.OK : HttpStatus.PAYMENT_REQUIRED);
        if (replayed) {
            response.header(IDEMPOTENT_REPLAYED, "true");
        }
        if (approved) {
            return response.body(new CreditCardResponse("Authorized"));
        }
        return response.body(apiError("DECLINED", "Payment declined"));
    }

    private static ResponseEntity<Object> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(apiError(code, message));
    }

    private static ApiError apiError(String code, String message) {
        return new ApiError(code, message, null, MDC.get(RequestTracingFilter.TRACE_ID), OffsetDateTime.now());
    }

    /** Identifies the card without keeping its number. */
    private static String fingerprint(String creditCardNumber) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(creditCardNumber.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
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
