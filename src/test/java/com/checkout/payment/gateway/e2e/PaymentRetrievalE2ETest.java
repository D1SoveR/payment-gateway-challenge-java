package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

@Tag("E2E")
class PaymentRetrievalE2ETest extends E2ETestBase {

  @Test
  void returnsStoredPaymentDetailsForAuthorizedAndDeclinedPayments() {
    ResponseEntity<String> authorized = createPaymentWithCardEndingIn(1, 100);
    String authorizedId = jsonOf(authorized).get(FIELD_ID).asText();
    ResponseEntity<String> fetchedAuthorized =
        exchange("/payment/" + authorizedId, HttpMethod.GET, new HttpHeaders(), null);
    assertThat(fetchedAuthorized.getStatusCode().value()).isEqualTo(200);
    assertPaymentResponseBody(fetchedAuthorized, 200, "Authorized");

    ResponseEntity<String> declined = createPaymentWithCardEndingIn(2, 100);
    String declinedId = jsonOf(declined).get(FIELD_ID).asText();
    ResponseEntity<String> fetchedDeclined =
        exchange("/payment/" + declinedId, HttpMethod.GET, new HttpHeaders(), null);
    assertThat(fetchedDeclined.getStatusCode().value()).isEqualTo(200);
    assertPaymentResponseBody(fetchedDeclined, 200, "Declined");
  }

  @Test
  void returnsNotFoundForUnknownPaymentId() {
    ResponseEntity<String> response = exchange("/payment/" + UUID.randomUUID(), HttpMethod.GET, new HttpHeaders(), null);

    assertError(response, 404, "PAYMENT_NOT_FOUND", null);
  }

  @Test
  void returnsBadRequestForMalformedPaymentId() {
    assertError(exchange("/payment/not-a-uuid", HttpMethod.GET, new HttpHeaders(), null), 400, "INVALID_PAYMENT_ID", null);
    assertError(exchange("/payment/123", HttpMethod.GET, new HttpHeaders(), null), 400, "INVALID_PAYMENT_ID", null);
    assertError(
        exchange("/payment/3fa85f64-5717-4562-b3fc-2c963f66afa", HttpMethod.GET, new HttpHeaders(), null),
        400,
        "INVALID_PAYMENT_ID",
        null);
  }

  @Test
  void returnsPendingPaymentWithNullStatusOnRetrieval() {
    ResponseEntity<String> response = createPaymentWithCardEndingIn(0, 100);

    // The zero-ending card makes the bank unavailable, so the gateway must leave the payment pending
    // instead of fabricating a final status.
    assertError(response, 503, "BANK_UNAVAILABLE", null);

    // TODO: retrieve the pending payment and assert a 200 response carrying a null status (open question OQ-11);
    // the pending payment identifier is not surfaced by the bank-failure response yet.
  }

  private ResponseEntity<String> createPaymentWithCardEndingIn(int lastDigit, int amount) {
    Map<String, Object> body = validPaymentBody(cardNumberEndingWith(lastDigit), amount);
    return exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(body));
  }
}
