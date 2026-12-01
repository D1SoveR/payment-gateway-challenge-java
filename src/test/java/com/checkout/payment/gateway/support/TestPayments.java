package com.checkout.payment.gateway.support;

import com.checkout.payment.gateway.model.PaymentRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Runtime-generated payment data for tests. Card numbers and CVVs are never literals.
 */
public final class TestPayments {

  private static final ObjectMapper MAPPER = new ObjectMapper()
      .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
      .findAndRegisterModules();

  private TestPayments() {
  }

  public static String cardNumberEndingWith(int lastDigit) {
    if (lastDigit < 0 || lastDigit > 9) {
      throw new IllegalArgumentException("lastDigit must be 0-9");
    }
    StringBuilder cardNumber = new StringBuilder(16);
    for (int i = 0; i < 15; i++) {
      cardNumber.append(ThreadLocalRandom.current().nextInt(10));
    }
    return cardNumber.append(lastDigit).toString();
  }

  public static String cvv() {
    int length = ThreadLocalRandom.current().nextBoolean() ? 3 : 4;
    StringBuilder cvv = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
      cvv.append(ThreadLocalRandom.current().nextInt(10));
    }
    return cvv.toString();
  }

  public static PaymentRequest validRequest() {
    return validRequest(cardNumberEndingWith(1));
  }

  public static PaymentRequest validRequest(String cardNumber) {
    return validRequest(cardNumber, 12, 2027, "GBP", 100, cvv());
  }

  public static PaymentRequest validRequest(String cardNumber, String currency, int amount) {
    return validRequest(cardNumber, 12, 2027, currency, amount, cvv());
  }

  public static PaymentRequest validRequest(
      String cardNumber,
      int expiryMonth,
      int expiryYear,
      String currency,
      int amount,
      String cvv) {
    PaymentRequest request = new PaymentRequest();
    request.setCardNumber(cardNumber);
    request.setExpiryMonth(expiryMonth);
    request.setExpiryYear(expiryYear);
    request.setCurrency(currency);
    request.setAmount(amount);
    request.setCvv(cvv);
    return request;
  }

  public static Clock fixedClock() {
    return Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);
  }

  public static String toJson(Object value) {
    try {
      return MAPPER.writeValueAsString(value);
    } catch (Exception exception) {
      throw new IllegalStateException("Unable to serialise test value", exception);
    }
  }
}
