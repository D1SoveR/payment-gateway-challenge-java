package com.checkout.payment.gateway.bank;

/**
 * Outcome of a single bank attempt. The authorization code is carried for completeness but is never
 * stored, returned to a caller, or printed by {@link #toString()}.
 */
public record BankResult(Kind kind, String authorizationCode) {

  public BankResult {
    if (kind == null) {
      throw new IllegalArgumentException("kind must not be null");
    }
  }

  public enum Kind {
    /** Bank has allowed the payment to be taken. */
    AUTHORIZED,
    /** Bank has explicitly stopped the payment from being taken. */
    DECLINED,
    /** Bank services are not available at a time (in known way, like bank API reporting downtime, or timing out). */
    UNAVAILABLE,
    /** Any other scenario is covered by an overall error. */
    ERROR
  }

  public static BankResult authorized(String authorizationCode) {
    return new BankResult(Kind.AUTHORIZED, authorizationCode);
  }

  public static BankResult declined() {
    return new BankResult(Kind.DECLINED, null);
  }

  public static BankResult unavailable() {
    return new BankResult(Kind.UNAVAILABLE, null);
  }

  public static BankResult error() {
    return new BankResult(Kind.ERROR, null);
  }

  @Override
  public String toString() {
    return "BankResult{kind=" + kind + '}';
  }
}
