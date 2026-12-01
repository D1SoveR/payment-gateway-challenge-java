package com.checkout.payment.gateway.model;

import java.util.Objects;
import java.util.UUID;

/**
 * Model for what the payment gateway sends back to the merchant 1) upon completion of payment attempt,
 * and 2) when the records of the previous payments are retrieved by the merchant.
 *
 * @param id                  UUID of the specific payment request, as tracked by the gateway
 * @param status              "Authorized" or "Declined", depending on the result`
 * @param lastFourCardDigits  The non-sensitive card information, enough for visual inspection
 * @param expiryMonth         Month of the card expiry.
 * @param expiryYear          Year of the card expiry.
 * @param currency            ISO code for the currency in which the payment has been made.
 * @param amount              Total payment amount in minor currency (e.g. 1037 would mean $10.37).
 */
public record PaymentResponse(
    UUID id,
    PaymentStatus status,
    String lastFourCardDigits,
    int expiryMonth,
    int expiryYear,
    String currency,
    int amount) {

  public static PaymentResponse from(PaymentRecord record) {
    Objects.requireNonNull(record.status(), "status must be final");
    return new PaymentResponse(
        record.id(),
        record.status(),
        record.cardSuffix(),
        record.expiryMonth(),
        record.expiryYear(),
        record.currency(),
        record.amount());
  }
}
