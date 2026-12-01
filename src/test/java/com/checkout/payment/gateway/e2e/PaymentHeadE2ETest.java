package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

@Tag("E2E")
class PaymentHeadE2ETest extends E2ETestBase {

  @Test
  void returnsHeadOfExistingPaymentWithEmptyBodyAndSameHeadersAsGet() {
    ResponseEntity<String> created = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(100)));
    String id = jsonOf(created).get(FIELD_ID).asText();

    ResponseEntity<String> get = exchange("/payment/" + id, HttpMethod.GET, new HttpHeaders(), null);
    ResponseEntity<String> head = exchange("/payment/" + id, HttpMethod.HEAD, new HttpHeaders(), null);

    assertThat(head.getStatusCode().value()).isEqualTo(200);
    assertThat(head.getBody()).isNullOrEmpty();
    assertThat(head.getHeaders().getContentType()).isEqualTo(get.getHeaders().getContentType());
    assertThat(head.getHeaders().getContentLength()).isEqualTo(get.getHeaders().getContentLength());
  }

  @Test
  void returnsHeadWithEmptyBodyForMalformedAndUnknownPaymentId() {
    ResponseEntity<String> malformed = exchange("/payment/not-a-uuid", HttpMethod.HEAD, new HttpHeaders(), null);
    assertThat(malformed.getStatusCode().value()).isEqualTo(400);
    assertThat(malformed.getBody()).isNullOrEmpty();

    ResponseEntity<String> unknown = exchange("/payment/" + UUID.randomUUID(), HttpMethod.HEAD, new HttpHeaders(), null);
    assertThat(unknown.getStatusCode().value()).isEqualTo(404);
    assertThat(unknown.getBody()).isNullOrEmpty();
  }

  @Test
  void returnsHeadOfHealthWithEmptyBodyAndJsonContentType() {
    ResponseEntity<String> head = exchange("/health", HttpMethod.HEAD, new HttpHeaders(), null);

    assertThat(head.getStatusCode().value()).isEqualTo(200);
    assertThat(head.getBody()).isNullOrEmpty();
    assertThat(head.getHeaders().getContentType()).isNotNull();
    assertThat(head.getHeaders().getContentType().toString())
        .as("Unexpected content type")
        .isEqualTo("application/json+health");
  }

  @Test
  void returnsMethodNotAllowedForHeadOnPaymentCollection() {
    ResponseEntity<String> head = exchange("/payment", HttpMethod.HEAD, new HttpHeaders(), null);

    assertMethodNotAllowed(head, "POST");
  }
}
