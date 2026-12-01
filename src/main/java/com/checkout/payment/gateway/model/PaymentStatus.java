package com.checkout.payment.gateway.model;

public enum PaymentStatus {
  Authorized,
  Declined;

  public static PaymentStatus fromStored(String value) {
    return value == null ? null : PaymentStatus.valueOf(value);
  }
}
