package com.checkout.payment.gateway.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Model representing the result of calling the bank from the payment gateway.
 *
 * @param authorized         True for payments have been allowed through, false for declined ones.
 * @param authorizationCode  Additional identifier for the payment attempt.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BankPaymentResponse(Boolean authorized, String authorizationCode) {

  @Override
  public String toString() {
    return "BankPaymentResponse[]";
  }

}
