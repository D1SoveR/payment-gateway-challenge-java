package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

@Tag("E2E")
class PaymentIdempotencyE2ETest extends E2ETestBase {

  @Test
  void replaysAuthorizedPaymentForIdenticalRequestWithSameKey() {
    Map<String, Object> body = validPaymentBody(100);
    String key = idempotencyKey();

    ResponseEntity<String> firstResponse = exchange("/payment", HttpMethod.POST, key, toJson(body));
    assertThat(firstResponse.getStatusCode().value()).isEqualTo(201);

    ResponseEntity<String> secondResponse = exchange("/payment", HttpMethod.POST, key, toJson(body));

    assertThat(secondResponse.getStatusCode().value()).isEqualTo(201);
    assertPaymentResponseBody(secondResponse, 201, "Authorized");
    assertIdenticalResponses(firstResponse, secondResponse);
  }

  @Test
  void replaysDeclinedPaymentForIdenticalRequestWithSameKey() {
    Map<String, Object> body = validPaymentBody(cardNumberEndingWith(2), 100);
    String key = idempotencyKey();

    ResponseEntity<String> firstResponse = exchange("/payment", HttpMethod.POST, key, toJson(body));
    assertThat(firstResponse.getStatusCode().value()).isEqualTo(201);

    ResponseEntity<String> secondResponse = exchange("/payment", HttpMethod.POST, key, toJson(body));

    assertThat(secondResponse.getStatusCode().value()).isEqualTo(201);
    assertPaymentResponseBody(secondResponse, 201, "Declined");
    assertIdenticalResponses(firstResponse, secondResponse);
  }

  @Test
  void returnsUnprocessableContentForIdempotencyKeyConflictWithDifferentCardNumber() {
    String key = idempotencyKey();
    ResponseEntity<String> firstResponse = exchange("/payment", HttpMethod.POST, key, toJson(validPaymentBody(cardNumberEndingWith(1), 100)));
    assertThat(firstResponse.getStatusCode().value()).isEqualTo(201);

    ResponseEntity<String> secondResponse = exchange("/payment", HttpMethod.POST, key, toJson(validPaymentBody(cardNumberEndingWith(3), 100)));

    assertError(secondResponse, 422, "IDEMPOTENCY_KEY_CONFLICT", null);
  }

  @Test
  void returnsUnprocessableContentForIdempotencyKeyConflictWithDifferentEvenEndingCardNumber() {
    String key = idempotencyKey();
    ResponseEntity<String> firstResponse = exchange("/payment", HttpMethod.POST, key, toJson(validPaymentBody(cardNumberEndingWith(2), 100)));
    assertThat(firstResponse.getStatusCode().value()).isEqualTo(201);

    ResponseEntity<String> secondResponse = exchange("/payment", HttpMethod.POST, key, toJson(validPaymentBody(cardNumberEndingWith(4), 100)));

    assertError(secondResponse, 422, "IDEMPOTENCY_KEY_CONFLICT", null);
  }

  @Test
  void createsSeparatePaymentsForSameRequestWithDifferentKeys() {
    ResponseEntity<String> firstResponse = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(100)));
    ResponseEntity<String> secondResponse = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(100)));

    assertThat(firstResponse.getStatusCode().value()).isEqualTo(201);
    assertThat(secondResponse.getStatusCode().value()).isEqualTo(201);
  }

  private void assertIdenticalResponses(ResponseEntity<String> firstResponse, ResponseEntity<String> secondResponse) {
    JsonNode firstJson = jsonOf(firstResponse);
    JsonNode secondJson = jsonOf(secondResponse);
    assertThat(secondJson.get(FIELD_ID).asText()).isEqualTo(firstJson.get(FIELD_ID).asText());
    assertThat(secondJson.get(FIELD_STATUS).asText()).isEqualTo(firstJson.get(FIELD_STATUS).asText());
    assertThat(secondJson.get(FIELD_LAST_FOUR).asText()).isEqualTo(firstJson.get(FIELD_LAST_FOUR).asText());
    assertThat(secondJson.get(FIELD_EXPIRY_MONTH).asInt()).isEqualTo(firstJson.get(FIELD_EXPIRY_MONTH).asInt());
    assertThat(secondJson.get(FIELD_EXPIRY_YEAR).asInt()).isEqualTo(firstJson.get(FIELD_EXPIRY_YEAR).asInt());
    assertThat(secondJson.get(FIELD_CURRENCY).asText()).isEqualTo(firstJson.get(FIELD_CURRENCY).asText());
    assertThat(secondJson.get(FIELD_AMOUNT).asInt()).isEqualTo(firstJson.get(FIELD_AMOUNT).asInt());
  }
}
