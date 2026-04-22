package com.example.shoppingcart.api;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        String code,
        String message,
        Object details,
        String traceId,
        OffsetDateTime timestamp
) {
}
