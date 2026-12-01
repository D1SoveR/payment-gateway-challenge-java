package com.checkout.payment.gateway.model;

import java.util.Locale;

/**
 * Model representing the request sent from the merchant into the payment gateway;
 * contains all the details required to make the payment, including sensitive data
 * of card number and CVV.
 */
public class PaymentRequest {

  /** Full card number; sensitive information, not to be logged or stored. */
  private String cardNumber;
  /** Month of the card expiry. */
  private Integer expiryMonth;
  /** Year of the card expiry. */
  private Integer expiryYear;
  /** ISO code for the currency in which the payment has been made. */
  private String currency;
  /** Total payment amount in minor currency (e.g. 1037 would mean $10.37). */
  private Integer amount;
  /** CVV number of the card; also sensitive information, not to be logged or stored. */
  private String cvv;

  public String getCardNumber() {
    return cardNumber;
  }
  public void setCardNumber(String cardNumber) {
    this.cardNumber = cardNumber;
  }

  public Integer getExpiryMonth() {
    return expiryMonth;
  }
  public void setExpiryMonth(Integer expiryMonth) {
    this.expiryMonth = expiryMonth;
  }

  public Integer getExpiryYear() {
    return expiryYear;
  }
  public void setExpiryYear(Integer expiryYear) {
    this.expiryYear = expiryYear;
  }

  public String getCurrency() {
    return currency;
  }
  public void setCurrency(String currency) {
    this.currency = currency == null ? null : currency.toUpperCase(Locale.ROOT);
  }

  public Integer getAmount() {
    return amount;
  }
  public void setAmount(Integer amount) {
    this.amount = amount;
  }

  public String getCvv() {
    return cvv;
  }
  public void setCvv(String cvv) {
    this.cvv = cvv;
  }

  /**
   * The last four digits of the card number can be stored for visual inspection of the records,
   * and for later retrieval by the merchant to verify the state of its payments.
   *
   * @return  The last four digits
   */
  public String getCardSuffix() {
    if (cardNumber == null || cardNumber.length() < 4) {
      return null;
    }
    return cardNumber.substring(cardNumber.length() - 4);
  }

  @Override
  public String toString() {
    return "PaymentRequest{"
        + "expiryMonth=" + expiryMonth
        + ", expiryYear=" + expiryYear
        + ", currency='" + currency + '\''
        + ", amount=" + amount
        + '}';
  }
}
