package com.checkout.payment.gateway.service;

import com.checkout.payment.gateway.model.PaymentRecord;
import org.springframework.stereotype.Component;

/**
 * Pure decision table for an idempotency lookup. The caller supplies the stored row (or {@code null}
 * when no row exists) and the hash of the incoming request, so the race handling stays testable
 * without touching storage.
 */
@Component
public class IdempotencyResolver {

  public enum Decision {
    NEW,
    REPLAY,
    CONFLICT,
    IN_PROGRESS
  }

  public Decision decide(PaymentRecord existing, String newHash) {
    if (existing == null) {
      return Decision.NEW;
    }
    if (!existing.requestHash().equals(newHash)) {
      return Decision.CONFLICT;
    }
    return existing.isPending() ? Decision.IN_PROGRESS : Decision.REPLAY;
  }
}
