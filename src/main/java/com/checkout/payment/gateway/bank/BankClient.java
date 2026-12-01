package com.checkout.payment.gateway.bank;

import com.checkout.payment.gateway.model.BankPaymentRequest;

public interface BankClient {
  BankResult send(BankPaymentRequest request);
}
