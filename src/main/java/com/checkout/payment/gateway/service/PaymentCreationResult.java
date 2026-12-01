package com.checkout.payment.gateway.service;

import com.checkout.payment.gateway.model.PaymentResponse;

/** Result of a create call: the final response and whether it was an idempotent replay. */
public record PaymentCreationResult(PaymentResponse response, boolean replay) {
}
