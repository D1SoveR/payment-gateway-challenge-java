package com.checkout.payment.gateway.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Model representing a payment attempt entry in the storage; used to track the payment process,
 * ensure we don't accidentally double-charge, and to show the merchant the state of the payments.
 *
 * @param id              Internal ID, purely for DB record differentiation.
 * @param idempotencyKey  Key sent with the payment request; used to determine where the same request
 *                        may have been sent twice, to avoid double-charging.
 * @param requestHash     Secure hash of the entire request; used to detect when different requests
 *                        may have been sent with the same idempotency key
 * @param requestedAt     Time of the request being made, for archival purposes
 * @param status          Indicates whether the request was successful, declined, or is ongoing
 * @param cardSuffix      Last four digits of the card used, acceptable for storage and inspection
 * @param expiryMonth     In which month does the used card expire, part of payment request
 * @param expiryYear      In which year does the used card expire, part of payment request
 * @param currency        ISO identifier for in which currency has the payment been made
 * @param amount          Total size of payment, in minor currency (e.g. 1037 would mean $10.37)
 */
public record PaymentRecord(
    UUID id,
    String idempotencyKey,
    String requestHash,
    Instant requestedAt,
    PaymentStatus status,
    String cardSuffix,
    int expiryMonth,
    int expiryYear,
    String currency,
    int amount) {

  public boolean isPending() {
    return status == null;
  }

}
