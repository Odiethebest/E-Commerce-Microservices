package com.example.shoppingcart;

/** A KV call that failed, after {@link #attempts()} attempts. */
public class KvUnavailableException extends RuntimeException {

    private final int attempts;

    public KvUnavailableException(int attempts, Throwable cause) {
        super(cause.getMessage(), cause);
        this.attempts = attempts;
    }

    public int attempts() {
        return attempts;
    }
}
