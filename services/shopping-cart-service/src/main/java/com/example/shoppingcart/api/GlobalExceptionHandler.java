package com.example.shoppingcart.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.OffsetDateTime;

/**
 * Maps every failure to the shared error schema (docs/runbooks/service-conventions.md).
 *
 * <ul>
 *   <li>{@link ServiceException}: its own status and code (docs/runbooks/failure-modes.md).</li>
 *   <li>Spring MVC's own errors, handled by {@link ResponseEntityExceptionHandler}: Spring's
 *       status and headers. Malformed JSON, a missing body, or a non-numeric path variable is
 *       400 {@code VALIDATION_ERROR}; an unknown route 404; a wrong method 405 (with
 *       {@code Allow}); a wrong content type 415.</li>
 *   <li>Anything else: 500 {@code INTERNAL_ERROR}, logged, with no internal details in the body.</li>
 * </ul>
 *
 * A catch-all {@code @ExceptionHandler(Exception.class)} on its own would turn those Spring MVC
 * client errors into 500s, because it runs before Spring's default resolver.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ServiceException.class)
    public ResponseEntity<ApiError> handleServiceException(ServiceException ex) {
        return ResponseEntity.status(ex.getStatus()).body(error(ex.getCode(), ex.getMessage(), ex.getDetails()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        log.error("Unexpected error while handling the request", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(error("INTERNAL_ERROR", "Unexpected server error", null));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex,
            Object body,
            HttpHeaders headers,
            HttpStatusCode statusCode,
            WebRequest request) {
        ApiError apiError;
        if (statusCode.is5xxServerError()) {
            log.error("Request failed with {}", statusCode.value(), ex);
            apiError = error("INTERNAL_ERROR", "Unexpected server error", null);
        } else {
            apiError = error(clientErrorCode(statusCode), reasonPhrase(statusCode), null);
        }
        // super keeps Spring's handling of an already committed response.
        return super.handleExceptionInternal(ex, apiError, headers, statusCode, request);
    }

    private static String clientErrorCode(HttpStatusCode statusCode) {
        if (statusCode.value() == HttpStatus.BAD_REQUEST.value()) {
            return "VALIDATION_ERROR";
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
