package com.checkout.payment.gateway.repository;

/**
 * Unchecked marker for a unique-constraint violation on {@code payments.idempotency_key}.
 *
 * The caller is expected to re-read the existing row and resolve the idempotency decision
 * instead of surfacing a database error.
 */
public class DuplicateIdempotencyKeyException extends RuntimeException {
  public DuplicateIdempotencyKeyException(String message) {
    super(message);
  }
  public DuplicateIdempotencyKeyException(String message, Throwable cause) {
    super(message, cause);
  }
}
