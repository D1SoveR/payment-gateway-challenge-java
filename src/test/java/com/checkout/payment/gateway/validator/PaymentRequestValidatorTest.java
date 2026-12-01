package com.checkout.payment.gateway.validator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.checkout.payment.gateway.config.GatewayProperties;
import com.checkout.payment.gateway.exception.ApiException;
import com.checkout.payment.gateway.exception.ErrorCode;
import com.checkout.payment.gateway.model.ErrorDetail;
import com.checkout.payment.gateway.model.PaymentRequest;
import com.checkout.payment.gateway.support.TestPayments;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Unit")
class PaymentRequestValidatorTest {

  // Fixed clock: 2026-12-01T10:00:00Z, so "now" is December 2026.
  private final Clock clock = TestPayments.fixedClock();
  private final PaymentRequestValidator validator =
      new PaymentRequestValidator(new GatewayProperties(), clock);

  // ---- helpers ------------------------------------------------------------------------------

  private static String digits(int length) {
    StringBuilder value = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
      value.append(ThreadLocalRandom.current().nextInt(10));
    }
    return value.toString();
  }

  private static PaymentRequest validRequest() {
    return TestPayments.validRequest(digits(16));
  }

  private List<ErrorDetail> detailsOf(PaymentRequest request) {
    ApiException exception = catchThrowableOfType(
        () -> validator.validate(request), ApiException.class);
    assertThat(exception).as("validation should have rejected the request").isNotNull();
    assertThat(exception.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
    return exception.getDetails();
  }

  private void assertValid(PaymentRequest request) {
    assertThatCode(() -> validator.validate(request)).doesNotThrowAnyException();
  }

  private void assertSingleFailure(PaymentRequest request, String field, String message) {
    List<ErrorDetail> details = detailsOf(request);
    assertThat(details).extracting(ErrorDetail::field).containsExactly(field);
    assertThat(details.get(0).message()).isEqualTo(message);
  }

  // ---- happy path ---------------------------------------------------------------------------

  @Test
  void acceptsAValidRequest() {
    assertValid(validRequest());
  }

  // ---- missing fields -----------------------------------------------------------------------

  @Test
  void rejectsMissingCardNumber() {
    PaymentRequest request = validRequest();
    request.setCardNumber(null);
    assertSingleFailure(request, "card_number", "is required");
  }

  @Test
  void rejectsMissingExpiryMonth() {
    PaymentRequest request = validRequest();
    request.setExpiryMonth(null);
    assertSingleFailure(request, "expiry_month", "is required");
  }

  @Test
  void rejectsMissingExpiryYear() {
    PaymentRequest request = validRequest();
    request.setExpiryYear(null);
    assertSingleFailure(request, "expiry_year", "is required");
  }

  @Test
  void rejectsMissingCurrency() {
    PaymentRequest request = validRequest();
    request.setCurrency(null);
    assertSingleFailure(request, "currency", "is required");
  }

  @Test
  void rejectsMissingAmount() {
    PaymentRequest request = validRequest();
    request.setAmount(null);
    assertSingleFailure(request, "amount", "is required");
  }

  @Test
  void rejectsMissingCvv() {
    PaymentRequest request = validRequest();
    request.setCvv(null);
    assertSingleFailure(request, "cvv", "is required");
  }

  // ---- card number --------------------------------------------------------------------------

  @Test
  void rejectsCardNumbersThatAreTooShortOrTooLong() {
    for (int length : new int[] {13, 20}) {
      PaymentRequest request = validRequest();
      request.setCardNumber(digits(length));
      assertSingleFailure(request, "card_number", "must be 14 to 19 numeric characters");
    }
  }

  @Test
  void acceptsCardNumbersOfFourteenAndNineteenDigits() {
    for (int length : new int[] {14, 19}) {
      PaymentRequest request = validRequest();
      request.setCardNumber(digits(length));
      assertValid(request);
    }
  }

  @Test
  void rejectsCardNumbersWithNonDigits() {
    String[] separators = {"a", " ", "-", "+"};
    for (String separator : separators) {
      PaymentRequest request = validRequest();
      String cardNumber = digits(15);
      request.setCardNumber(cardNumber.substring(0, 4) + separator + cardNumber.substring(5));
      assertSingleFailure(request, "card_number", "must be 14 to 19 numeric characters");
    }
  }

  @Test
  void rejectsCardNumbersWithUnicodeDigits() {
    PaymentRequest request = validRequest();
    request.setCardNumber("٤".repeat(16));
    assertSingleFailure(request, "card_number", "must be 14 to 19 numeric characters");
  }

  // ---- expiry month -------------------------------------------------------------------------

  @Test
  void rejectsMonthsOutsideOneToTwelve() {
    for (int month : new int[] {0, 13, -1}) {
      PaymentRequest request = validRequest();
      request.setExpiryMonth(month);
      assertSingleFailure(request, "expiry_month", "must be between 1 and 12");
    }
  }

  @Test
  void acceptsFirstAndLastMonth() {
    for (int month : new int[] {1, 12}) {
      PaymentRequest request = validRequest();
      request.setExpiryMonth(month);
      assertValid(request);
    }
  }

  // ---- expiry year --------------------------------------------------------------------------

  @Test
  void rejectsTwoDigitYear() {
    PaymentRequest request = validRequest();
    request.setExpiryYear(27);
    assertSingleFailure(request, "expiry_year", "must be a four-digit year");
  }

  @Test
  void rejectsYearAbove2100() {
    PaymentRequest request = validRequest();
    request.setExpiryYear(2101);
    assertSingleFailure(request, "expiry_year", "must be a four-digit year");
  }

  @Test
  void acceptsYear2100() {
    PaymentRequest request = validRequest();
    request.setExpiryYear(2100);
    assertValid(request);
  }

  @Test
  void rejectsPastExpiryCombination() {
    PaymentRequest request = validRequest();
    request.setExpiryMonth(11);
    request.setExpiryYear(2026);
    assertSingleFailure(request, "expiry_year", "must not be in the past");
  }

  @Test
  void rejectsPastYear() {
    PaymentRequest request = validRequest();
    request.setExpiryMonth(12);
    request.setExpiryYear(2025);
    assertSingleFailure(request, "expiry_year", "must not be in the past");
  }

  @Test
  void acceptsCurrentMonth() {
    PaymentRequest request = validRequest();
    request.setExpiryMonth(12);
    request.setExpiryYear(2026);
    assertValid(request);
  }

  @Test
  void acceptsFutureExpiry() {
    PaymentRequest request = validRequest();
    request.setExpiryMonth(1);
    request.setExpiryYear(2027);
    assertValid(request);
  }

  // ---- currency -----------------------------------------------------------------------------

  @Test
  void acceptsSupportedCurrenciesInAnyCasing() {
    for (String currency : new String[] {"GBP", "gbp", "Gbp", "USD", "EUR"}) {
      PaymentRequest request = validRequest();
      request.setCurrency(currency);
      assertValid(request);
    }
  }

  @Test
  void rejectsUnsupportedCurrencies() {
    for (String currency : new String[] {"US", "USDD", "JPY"}) {
      PaymentRequest request = validRequest();
      request.setCurrency(currency);
      assertSingleFailure(request, "currency", "must be one of GBP, USD, EUR");
    }
  }

  @Test
  void buildCurrencyMessageFromConfiguredSet() {
    GatewayProperties properties = new GatewayProperties();
    properties.setCurrencies(List.of("gbp", "chf"));
    PaymentRequestValidator configuredValidator = new PaymentRequestValidator(properties, clock);
    PaymentRequest request = validRequest();
    request.setCurrency("JPY");
    ApiException exception = catchThrowableOfType(
        () -> configuredValidator.validate(request), ApiException.class);
    assertThat(exception.getDetails()).hasSize(1);
    assertThat(exception.getDetails().get(0).message()).isEqualTo("must be one of GBP, CHF");
  }

  // ---- amount -------------------------------------------------------------------------------

  @Test
  void acceptsAmountBounds() {
    for (int amount : new int[] {1, 1050, 100_000_000}) {
      PaymentRequest request = validRequest();
      request.setAmount(amount);
      assertValid(request);
    }
  }

  @Test
  void rejectsAmountsOutOfBounds() {
    for (int amount : new int[] {0, -1, 100_000_001}) {
      PaymentRequest request = validRequest();
      request.setAmount(amount);
      assertSingleFailure(request, "amount", "must be an integer between 1 and 100000000");
    }
  }

  // ---- CVV ----------------------------------------------------------------------------------

  @Test
  void acceptsThreeAndFourDigitCvv() {
    PaymentRequest request = validRequest();
    request.setCvv(digits(3));
    assertValid(request);
    request.setCvv("0" + digits(3));
    assertValid(request);
  }

  @Test
  void rejectsCvvWithWrongLengthOrNonDigits() {
    for (String cvv : new String[] {digits(2), digits(5), digits(2) + "a"}) {
      PaymentRequest request = validRequest();
      request.setCvv(cvv);
      assertSingleFailure(request, "cvv", "must be 3 or 4 numeric characters");
    }
  }

  // ---- aggregation --------------------------------------------------------------------------

  @Test
  void collectsOneDetailPerFailingFieldInFieldOrder() {
    PaymentRequest request = validRequest();
    request.setCardNumber(digits(13));
    request.setCvv("12");
    List<ErrorDetail> details = detailsOf(request);
    assertThat(details).extracting(ErrorDetail::field).containsExactly("card_number", "cvv");
  }

  @Test
  void collectsAllFailingFieldsInFieldOrder() {
    PaymentRequest request = new PaymentRequest();
    List<ErrorDetail> details = detailsOf(request);
    assertThat(details).extracting(ErrorDetail::field)
        .containsExactly("card_number", "expiry_month", "expiry_year", "currency", "amount", "cvv");
    assertThat(details).extracting(ErrorDetail::message).containsOnly("is required");
  }

  // ---- no card data in messages -------------------------------------------------------------

  @Test
  void messagesNeverContainTheSubmittedCardNumberOrCvv() {
    String cardNumber = digits(13);
    String cvv = digits(2);
    PaymentRequest request = validRequest();
    request.setCardNumber(cardNumber);
    request.setCvv(cvv);
    String messages = detailsOf(request).stream()
        .map(ErrorDetail::message)
        .collect(Collectors.joining(" "));
    assertThat(messages.contains(cardNumber)).as("card number must not be echoed").isFalse();
    assertThat(messages.contains(cvv)).as("cvv must not be echoed").isFalse();
  }

  @Test
  void messagesNeverContainAValidCardNumberOrCvv() {
    String cardNumber = digits(16);
    String cvv = digits(3);
    PaymentRequest request = validRequest();
    request.setCardNumber(cardNumber);
    request.setCvv(cvv);
    request.setAmount(0);
    String messages = detailsOf(request).stream()
        .map(ErrorDetail::message)
        .collect(Collectors.joining(" "));
    assertThat(messages.contains(cardNumber)).as("card number must not be echoed").isFalse();
    assertThat(messages.contains(cvv)).as("cvv must not be echoed").isFalse();
  }

  // ---- idempotency key ----------------------------------------------------------------------

  @Test
  void rejectsInvalidIdempotencyKeys() {
    String tooLong = "a".repeat(65);
    for (String key : new String[] {null, "", tooLong, "key with space", "key_with_underscore",
        "key@example"}) {
      ApiException exception = catchThrowableOfType(
          () -> validator.validateIdempotencyKey(key), ApiException.class);
      assertThat(exception).as("invalid idempotency key should be rejected").isNotNull();
      assertThat(exception.getCode()).isEqualTo(ErrorCode.INVALID_IDEMPOTENCY_KEY);
    }
  }

  @Test
  void rejectsKeysThatWouldNeedTrimming() {
    assertThatThrownBy(() -> validator.validateIdempotencyKey(" key"))
        .isInstanceOf(ApiException.class);
    assertThatThrownBy(() -> validator.validateIdempotencyKey("key "))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void acceptsAllowedIdempotencyKeys() {
    String allowed = "Aa0-./+\\";
    assertThatCode(() -> validator.validateIdempotencyKey(allowed)).doesNotThrowAnyException();
    assertThatCode(() -> validator.validateIdempotencyKey("a")).doesNotThrowAnyException();
    assertThatCode(() -> validator.validateIdempotencyKey("a".repeat(32))).doesNotThrowAnyException();
    assertThatCode(() -> validator.validateIdempotencyKey("a".repeat(64))).doesNotThrowAnyException();
  }

  // ---- model contract the validator relies on -----------------------------------------------

  @Test
  void modelUppercasesCurrencyOnAssignment() {
    PaymentRequest request = validRequest();
    request.setCurrency("gbp");
    assertThat(request.getCurrency()).isEqualTo("GBP");
  }

  @Test
  void validationDoesNotModifyTheRequest() {
    PaymentRequest request = validRequest();
    request.setCurrency("gbp");
    String cardNumber = request.getCardNumber();
    String cvv = request.getCvv();
    Integer amount = request.getAmount();
    assertValid(request);
    assertThat(request.getCardNumber().equals(cardNumber)).as("card number must be unchanged")
        .isTrue();
    assertThat(request.getCvv().equals(cvv)).as("cvv must be unchanged").isTrue();
    assertThat(request.getAmount()).isEqualTo(amount);
  }

  @Test
  void cardSuffixKeepsLeadingZero() {
    PaymentRequest request = validRequest();
    request.setCardNumber(digits(12) + "0006");
    assertThat(request.getCardSuffix()).isEqualTo("0006");
  }

  @Test
  void cardSuffixIsNullWithoutAFullSuffix() {
    PaymentRequest request = validRequest();
    request.setCardNumber(null);
    assertThat(request.getCardSuffix()).isNull();
    request.setCardNumber("123");
    assertThat(request.getCardSuffix()).isNull();
  }
}
