package com.cs6650.creditcard.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/** The simulated issuer: approves a payment with probability {@code app.credit-card.approval-rate}. */
@Component
public class ApprovalPolicy {

    private final double approvalRate;

    public ApprovalPolicy(
            @Value("${app.credit-card.approval-rate:${creditcard.authorization.approval-rate:0.9}}") double approvalRate) {
        this.approvalRate = approvalRate;
    }

    public boolean approve() {
        return ThreadLocalRandom.current().nextDouble() < approvalRate;
    }
}
