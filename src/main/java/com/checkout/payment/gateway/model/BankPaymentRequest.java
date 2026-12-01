package com.checkout.payment.gateway.model;

/**
 * Model representing the request made from the payment gateway into the actual bank to take
 * the money from the client's account.
 */
public record BankPaymentRequest(
    String cardNumber,
    String expiryDate,
    String currency,
    int amount,
    String cvv) {

  @Override
  public String toString() {
    return "BankPaymentRequest{"
        + ", expiryDate='" + expiryDate + '\''
        + ", currency='" + currency + '\''
        + ", amount=" + amount
        + '}';
  }
}
