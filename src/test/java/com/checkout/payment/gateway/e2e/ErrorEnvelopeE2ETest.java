package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

@Tag("E2E")
class ErrorEnvelopeE2ETest extends E2ETestBase {

  @Test
  void returnsValidationErrorEnvelopeForInvalidFields() {
    Map<String, Object> body = validPaymentBody(100);
    body.put("expiry_month", 13);

    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(body));

    assertError(response, 400, "VALIDATION_ERROR", Map.of("expiry_month", "must be between 1 and 12"));
  }

  @Test
  void returnsInvalidRequestBodyErrorForMalformedJson() {
    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), "{not valid json");

    assertError(response, 400, "INVALID_REQUEST_BODY", null);
  }

  @Test
  void returnsBadRequestForMalformedPaymentId() {
    ResponseEntity<String> response = exchange("/payment/not-a-uuid", HttpMethod.GET, new HttpHeaders(), null);

    assertError(response, 400, "INVALID_PAYMENT_ID", null);
  }

  @Test
  void returnsBadRequestForInvalidIdempotencyKey() {
    ResponseEntity<String> missingKeyResponse = exchange("/payment", HttpMethod.POST, new HttpHeaders(), toJson(validPaymentBody(100)));
    assertError(missingKeyResponse, 400, "INVALID_IDEMPOTENCY_KEY", null);

    ResponseEntity<String> overlongKeyResponse =
        exchange("/payment", HttpMethod.POST, "abcdefghijklmnopqrstuvwxyz0123456abcdefghijklmnopqrstuvwxyz0123456abcdefghijklmnopqrstuvwxyz0123456", toJson(validPaymentBody(100)));
    assertError(overlongKeyResponse, 400, "INVALID_IDEMPOTENCY_KEY", null);
  }

  @Test
  void returnsNotFoundErrorEnvelopeForUnknownPayment() {
    ResponseEntity<String> response = exchange("/payment/" + java.util.UUID.randomUUID(), HttpMethod.GET, new HttpHeaders(), null);

    assertError(response, 404, "PAYMENT_NOT_FOUND", null);
  }

  @Test
  void returnsNotFoundErrorEnvelopeForUnknownRoute() {
    ResponseEntity<String> response = exchange("/unknown", HttpMethod.GET, new HttpHeaders(), null);

    assertError(response, 404, "ROUTE_NOT_FOUND", null);
  }

  @Test
  void returnsMethodNotAllowedErrorEnvelopeForUnsupportedMethod() {
    ResponseEntity<String> response = exchange("/payment/" + java.util.UUID.randomUUID(), HttpMethod.DELETE, new HttpHeaders(), null);

    assertMethodNotAllowed(response, "GET", "HEAD");
    assertError(response, 405, "METHOD_NOT_ALLOWED", null);
  }

  @Test
  void returnsUnprocessableContentForIdempotencyKeyConflict() {
    String key = idempotencyKey();
    ResponseEntity<String> firstResponse = exchange("/payment", HttpMethod.POST, key, toJson(validPaymentBody(cardNumberEndingWith(1), 100)));
    assertThat(firstResponse.getStatusCode().value()).isEqualTo(201);

    ResponseEntity<String> secondResponse = exchange("/payment", HttpMethod.POST, key, toJson(validPaymentBody(cardNumberEndingWith(2), 100)));

    assertError(secondResponse, 422, "IDEMPOTENCY_KEY_CONFLICT", null);
  }

  @Test
  void returnsConflictWhilePaymentIsPending() {
    String key = idempotencyKey();
    Map<String, Object> body = validPaymentBody(cardNumberEndingWith(0), 100);
    ResponseEntity<String> firstResponse = exchange("/payment", HttpMethod.POST, key, toJson(body));
    assertError(firstResponse, 503, "BANK_UNAVAILABLE", null);

    ResponseEntity<String> secondResponse = exchange("/payment", HttpMethod.POST, key, toJson(body));

    assertError(secondResponse, 409, "PAYMENT_IN_PROGRESS", null);
  }

  @Test
  void returnsBankUnavailableErrorEnvelopeForZeroEndingCard() {
    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(cardNumberEndingWith(0), 100)));

    assertError(response, 503, "BANK_UNAVAILABLE", null);
  }

  @Test
  void returnsBankErrorErrorEnvelopeForUnexpectedBankResponse() {
    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(100)));

    assertError(response, 502, "BANK_ERROR", null);
  }

  @Test
  void errorResponsesDoNotLeakSubmittedCardData() {
    Map<String, Object> body = validPaymentBody(100);
    String cardNumber = (String) body.get(FIELD_CARD_NUMBER);
    String cvv = (String) body.get(FIELD_CVV);
    body.put("expiry_month", 13);

    ResponseEntity<String> response = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(body));

    assertError(response, 400, "VALIDATION_ERROR", Map.of("expiry_month", "must be between 1 and 12"));
    assertThat(response.getBody()).doesNotContain(cardNumber).doesNotContain(cvv);
  }
}
