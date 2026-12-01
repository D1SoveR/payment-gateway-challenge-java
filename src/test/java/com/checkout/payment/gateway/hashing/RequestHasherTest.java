package com.checkout.payment.gateway.hashing;

import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.config.GatewayProperties;
import com.checkout.payment.gateway.model.PaymentRequest;
import com.checkout.payment.gateway.support.TestPayments;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Unit")
class RequestHasherTest {

  private static String digits(int length) {
    StringBuilder value = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
      value.append(ThreadLocalRandom.current().nextInt(10));
    }
    return value.toString();
  }

  private static RequestHasher hasher(String salt) {
    GatewayProperties properties = new GatewayProperties();
    properties.setHashSalt(salt);
    return new RequestHasher(properties);
  }

  private static PaymentRequest request() {
    return TestPayments.validRequest(digits(16));
  }

  @Test
  void identicalInputHashesIdentically() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest request = request();
    assertThat(hasher.hash(request)).isEqualTo(hasher.hash(request));
  }

  @Test
  void hashingTwiceOnOneInstanceIsStable() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest request = request();
    String first = hasher.hash(request);
    String second = hasher.hash(request);
    assertThat(second).isEqualTo(first);
  }

  @Test
  void outputIsSixtyFourLowercaseHexCharacters() {
    assertThat(hasher("test-salt").hash(request())).matches("^[0-9a-f]{64}$");
  }

  @Test
  void changingTheCardNumberChangesTheHash() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest first = request();
    PaymentRequest second = request();
    second.setCardNumber(digits(16));
    assertThat(hasher.hash(second)).isNotEqualTo(hasher.hash(first));
  }

  @Test
  void changingTheExpiryMonthChangesTheHash() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest first = request();
    PaymentRequest second = request();
    second.setExpiryMonth(first.getExpiryMonth() == 12 ? 11 : 12);
    assertThat(hasher.hash(second)).isNotEqualTo(hasher.hash(first));
  }

  @Test
  void changingTheExpiryYearChangesTheHash() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest first = request();
    PaymentRequest second = request();
    second.setExpiryYear(first.getExpiryYear() + 1);
    assertThat(hasher.hash(second)).isNotEqualTo(hasher.hash(first));
  }

  @Test
  void changingTheCvvChangesTheHash() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest first = request();
    PaymentRequest second = request();
    String cvv = first.getCvv();
    char last = cvv.charAt(cvv.length() - 1);
    second.setCvv(cvv.substring(0, cvv.length() - 1) + (last == '9' ? '0' : (char) (last + 1)));
    assertThat(hasher.hash(second)).isNotEqualTo(hasher.hash(first));
  }

  @Test
  void changingTheCurrencyChangesTheHash() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest first = request();
    PaymentRequest second = request();
    second.setCurrency(first.getCurrency().equals("USD") ? "EUR" : "USD");
    assertThat(hasher.hash(second)).isNotEqualTo(hasher.hash(first));
  }

  @Test
  void changingTheAmountChangesTheHash() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest first = request();
    PaymentRequest second = request();
    second.setAmount(first.getAmount() + 1);
    assertThat(hasher.hash(second)).isNotEqualTo(hasher.hash(first));
  }

  @Test
  void differentSaltsProduceDifferentHashes() {
    PaymentRequest request = request();
    assertThat(hasher("salt-a").hash(request)).isNotEqualTo(hasher("salt-b").hash(request));
  }

  @Test
  void setterOrderDoesNotAffectTheHash() {
    RequestHasher hasher = hasher("test-salt");
    PaymentRequest first = request();

    PaymentRequest second = new PaymentRequest();
    second.setCvv(first.getCvv());
    second.setAmount(first.getAmount());
    second.setCurrency(first.getCurrency());
    second.setExpiryYear(first.getExpiryYear());
    second.setExpiryMonth(first.getExpiryMonth());
    second.setCardNumber(first.getCardNumber());

    assertThat(hasher.hash(second)).isEqualTo(hasher.hash(first));
  }

  @Test
  void canonicalFormIsSaltedPipeSeparatedWithPaddedMonth() throws Exception {
    String salt = "test-salt";
    RequestHasher hasher = hasher(salt);
    PaymentRequest request = request();
    request.setExpiryMonth(1);
    request.setExpiryYear(2027);

    String canonical = salt
        + "|" + request.getCardNumber()
        + "|01/2027"
        + "|" + request.getCvv()
        + "|" + request.getCurrency()
        + "|" + request.getAmount();
    String expected = java.util.HexFormat.of().formatHex(
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

    assertThat(hasher.hash(request)).isEqualTo(expected);
  }
}
