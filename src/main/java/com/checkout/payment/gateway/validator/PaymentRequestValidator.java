package com.checkout.payment.gateway.validator;

import com.checkout.payment.gateway.config.GatewayProperties;
import com.checkout.payment.gateway.exception.ApiException;
import com.checkout.payment.gateway.exception.ErrorCode;
import com.checkout.payment.gateway.model.ErrorDetail;
import com.checkout.payment.gateway.model.PaymentRequest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Validates a payment request and the idempotency key. Collects one detail per failing field and
 * never echoes the submitted values, so no card number or CVV can reach an error response.
 */
@Component
public class PaymentRequestValidator {

  private static final Pattern CARD_NUMBER = Pattern.compile("[0-9]{14,19}");
  private static final Pattern CVV = Pattern.compile("[0-9]{3,4}");
  private static final Pattern IDEMPOTENCY_KEY =
      Pattern.compile("[A-Za-z0-9.+/\\\\-]{1,64}");

  private static final int MIN_EXPIRY_YEAR = 1000;
  private static final int MAX_EXPIRY_YEAR = 2100;
  private static final int MIN_AMOUNT = 1;
  private static final int MAX_AMOUNT = 100_000_000;

  private static final String REQUIRED = "is required";

  private final GatewayProperties properties;
  private final Clock clock;

  public PaymentRequestValidator(GatewayProperties properties, Clock clock) {
    this.properties = properties;
    this.clock = clock;
  }

  /**
   * Performs the full validation of the given payment request; should any pop up,
   * throws an exception with all the failed validation lines for the API to report,
   * otherwise completes without any changes.
   *
   * @param request  Request made by the merchant to the payment gateway
   */
  public void validate(PaymentRequest request) {
    List<ErrorDetail> details = new ArrayList<>();
    validateCardNumber(request.getCardNumber(), details);
    Integer month = validateExpiryMonth(request.getExpiryMonth(), details);
    validateExpiryYear(request.getExpiryYear(), month, details);
    validateCurrency(request.getCurrency(), details);
    validateAmount(request.getAmount(), details);
    validateCvv(request.getCvv(), details);
    if (!details.isEmpty()) {
      throw ApiException.validation(details);
    }
  }

  public void validateIdempotencyKey(String key) {
    if (key == null || !IDEMPOTENCY_KEY.matcher(key).matches()) {
      throw new ApiException(ErrorCode.INVALID_IDEMPOTENCY_KEY);
    }
  }

  private void validateCardNumber(String cardNumber, List<ErrorDetail> details) {
    if (cardNumber == null) {
      details.add(new ErrorDetail("card_number", REQUIRED));
    } else if (!CARD_NUMBER.matcher(cardNumber).matches()) {
      details.add(new ErrorDetail("card_number", "must be 14 to 19 numeric characters"));
    }
  }

  /** Returns the month when it is valid, so the combined expiry check can use it. */
  private Integer validateExpiryMonth(Integer month, List<ErrorDetail> details) {
    if (month == null) {
      details.add(new ErrorDetail("expiry_month", REQUIRED));
      return null;
    }
    if (month < 1 || month > 12) {
      details.add(new ErrorDetail("expiry_month", "must be between 1 and 12"));
      return null;
    }
    return month;
  }

  private void validateExpiryYear(Integer year, Integer month, List<ErrorDetail> details) {
    if (year == null) {
      details.add(new ErrorDetail("expiry_year", REQUIRED));
      return;
    }
    if (year < MIN_EXPIRY_YEAR || year > MAX_EXPIRY_YEAR) {
      details.add(new ErrorDetail("expiry_year", "must be a four-digit year"));
      return;
    }
    if (month == null) {
      return;
    }
    YearMonth expiry = YearMonth.of(year, month);
    if (expiry.isBefore(YearMonth.from(LocalDate.now(clock)))) {
      details.add(new ErrorDetail("expiry_year", "must not be in the past"));
    }
  }

  private void validateCurrency(String currency, List<ErrorDetail> details) {
    if (currency == null) {
      details.add(new ErrorDetail("currency", REQUIRED));
      return;
    }
    boolean supported = currency.length() == 3 && properties.getCurrencies().stream()
        .anyMatch(configured -> configured.equalsIgnoreCase(currency));
    if (!supported) {
      details.add(new ErrorDetail("currency", "must be one of " + configuredCurrencies()));
    }
  }

  private String configuredCurrencies() {
    List<String> currencies = new ArrayList<>();
    for (String currency : properties.getCurrencies()) {
      currencies.add(currency.toUpperCase(Locale.ROOT));
    }
    return String.join(", ", currencies);
  }

  private void validateAmount(Integer amount, List<ErrorDetail> details) {
    if (amount == null) {
      details.add(new ErrorDetail("amount", REQUIRED));
    } else if (amount < MIN_AMOUNT || amount > MAX_AMOUNT) {
      details.add(new ErrorDetail("amount", "must be an integer between 1 and 100000000"));
    }
  }

  private void validateCvv(String cvv, List<ErrorDetail> details) {
    if (cvv == null) {
      details.add(new ErrorDetail("cvv", REQUIRED));
    } else if (!CVV.matcher(cvv).matches()) {
      details.add(new ErrorDetail("cvv", "must be 3 or 4 numeric characters"));
    }
  }
}
