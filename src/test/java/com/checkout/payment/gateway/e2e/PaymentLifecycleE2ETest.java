package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

@Tag("E2E")
class PaymentLifecycleE2ETest extends E2ETestBase {

  @Test
  void returnsAuthorizedStatusForValidPaymentWithOddEndingCard() {
    Map<String, Object> body = validPaymentBody(100);

    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(body));

    assertThat(response.getStatusCode().value())
        .as("A valid payment with an odd-ending card must be finalised as Authorized")
        .isEqualTo(201);
    assertPaymentResponseBody(response, 201, "Authorized");
  }

  @Test
  void returnsDeclinedStatusForValidPaymentWithEvenEndingCard() {
    Map<String, Object> body = validPaymentBody(cardNumberEndingWith(2), 100);

    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(body));

    assertThat(response.getStatusCode().value())
        .as("A valid payment with a non-zero even-ending card must be finalised as Declined")
        .isEqualTo(201);
    assertPaymentResponseBody(response, 201, "Declined");
  }

  @Test
  void returnsBankUnavailableForValidPaymentWithZeroEndingCard() {
    Map<String, Object> body = validPaymentBody(cardNumberEndingWith(0), 100);

    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(body));

    assertError(response, 503, "BANK_UNAVAILABLE", null);
  }

  @Test
  void paymentResponseContainsOnlyCardSuffixData() {
    Map<String, Object> body = validPaymentBody(100);
    String cardNumber = (String) body.get(FIELD_CARD_NUMBER);
    String cvv = (String) body.get(FIELD_CVV);

    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(body));

    assertPaymentResponseBody(response, 201, "Authorized");
    JsonNode json = jsonOf(response);
    assertThat(json.get(FIELD_LAST_FOUR).asText()).hasSize(4);
    assertThat(json.get(FIELD_LAST_FOUR).asText()).isEqualTo(cardNumber.substring(cardNumber.length() - 4));
    assertThat(response.getBody()).doesNotContain(cardNumber).doesNotContain(cvv);
  }

  @Test
  void usesExactStatusStringsForFinalPaymentStates() {
    ResponseEntity<String> authorized = createPaymentWithCardEndingIn(1, 100);
    ResponseEntity<String> declined = createPaymentWithCardEndingIn(2, 100);

    assertThat(jsonOf(authorized).get(FIELD_STATUS).asText()).isEqualTo("Authorized");
    assertThat(jsonOf(declined).get(FIELD_STATUS).asText()).isEqualTo("Declined");
  }

  @Test
  void passesAmountThroughWithoutMinorUnitScaling() {
    ResponseEntity<String> amountOneResponse = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(1)));
    ResponseEntity<String> amountThousandResponse = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(1050)));

    assertThat(amountOneResponse.getStatusCode().value()).isEqualTo(201);
    assertThat(amountThousandResponse.getStatusCode().value()).isEqualTo(201);

    JsonNode amountOne = jsonOf(amountOneResponse);
    JsonNode amountThousand = jsonOf(amountThousandResponse);
    assertThat(amountOne.get(FIELD_AMOUNT).asInt()).isEqualTo(1);
    assertThat(amountThousand.get(FIELD_AMOUNT).asInt()).isEqualTo(1050);
  }

  private ResponseEntity<String> createPaymentWithCardEndingIn(int lastDigit, int amount) {
    Map<String, Object> body = validPaymentBody(cardNumberEndingWith(lastDigit), amount);
    return exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(body));
  }
}
