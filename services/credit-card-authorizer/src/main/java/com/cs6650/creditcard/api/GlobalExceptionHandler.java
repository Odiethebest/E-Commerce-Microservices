package com.cs6650.creditcard.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.OffsetDateTime;

/**
 * Maps every failure to the shared error schema (docs/runbooks/service-conventions.md).
 *
 * <ul>
 *   <li>A failed field rule ({@code @Valid}): 400 {@code INVALID_FORMAT} with the field's message.</li>
 *   <li>Spring MVC's other errors, handled by {@link ResponseEntityExceptionHandler}: Spring's status
 *       and headers. Malformed JSON, a missing body, or a bad path variable is 400
 *       {@code INVALID_FORMAT}; an unknown route 404; a wrong method 405 (with {@code Allow}); a wrong
 *       content type 415.</li>
 *   <li>Anything else: 500 {@code INTERNAL_ERROR}, logged, with no internal details in the body.</li>
 * </ul>
 *
 * A catch-all {@code @ExceptionHandler(Exception.class)} on its own would turn those Spring MVC
 * client errors into 500s, because it runs before Spring's default resolver.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    /**
     * The code this service uses for a request it can't accept as sent. shopping-cart-service
     * maps a 400 from here to INVALID_FORMAT and does not retry it.
     */
    private static final String BAD_REQUEST_CODE = "INVALID_FORMAT";

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        log.error("Unexpected error while handling the request", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(error("INTERNAL_ERROR", "Unexpected server error", null));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        FieldError fieldError = ex.getBindingResult().getFieldError();
        String message = fieldError != null ? fieldError.getDefaultMessage() : "Invalid request format";
        return handleExceptionInternal(ex, error(BAD_REQUEST_CODE, message, null), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex,
            Object body,
            HttpHeaders headers,
            HttpStatusCode statusCode,
            WebRequest request) {
        Object apiError = body;
        if (!(body instanceof ApiError)) {
            if (statusCode.is5xxServerError()) {
                log.error("Request failed with {}", statusCode.value(), ex);
                apiError = error("INTERNAL_ERROR", "Unexpected server error", null);
            } else {
                apiError = error(clientErrorCode(statusCode), reasonPhrase(statusCode), null);
            }
        }
        // super keeps Spring's handling of an already committed response.
        return super.handleExceptionInternal(ex, apiError, headers, statusCode, request);
    }

    private static String clientErrorCode(HttpStatusCode statusCode) {
        if (statusCode.value() == HttpStatus.BAD_REQUEST.value()) {
            return BAD_REQUEST_CODE;
        }
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        return status != null ? status.name() : "CLIENT_ERROR";
    }

    private static String reasonPhrase(HttpStatusCode statusCode) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        return status != null ? status.getReasonPhrase() : "Request rejected";
    }

    private ApiError error(String code, String message, Object details) {
        return new ApiError(code, message, details, MDC.get(RequestTracingFilter.TRACE_ID), OffsetDateTime.now());
    }
}
