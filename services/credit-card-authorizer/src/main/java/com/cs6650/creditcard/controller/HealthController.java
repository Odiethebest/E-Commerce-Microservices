package com.cs6650.creditcard.controller;

import com.cs6650.creditcard.api.HealthResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

@RestController
public class HealthController {

    @GetMapping("/health")
    public HealthResponse health() {
        return new HealthResponse("UP", "credit-card-authorizer", OffsetDateTime.now());
    }
}
