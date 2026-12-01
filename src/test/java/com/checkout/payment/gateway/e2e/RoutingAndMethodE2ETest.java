package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

@Tag("E2E")
class RoutingAndMethodE2ETest extends E2ETestBase {

  @Test
  void returnsNotFoundForUnknownRoutes() {
    assertError(exchange("/unknown", HttpMethod.GET, new HttpHeaders(), null), 404, "ROUTE_NOT_FOUND", null);
    assertError(exchange("/unknown", HttpMethod.POST, new HttpHeaders(), "{}"), 404, "ROUTE_NOT_FOUND", null);
    assertError(
        exchange("/payment/" + UUID.randomUUID() + "/extra", HttpMethod.GET, new HttpHeaders(), null),
        404,
        "ROUTE_NOT_FOUND",
        null);
  }

  @Test
  void returnsMethodNotAllowedForUnsupportedMethodsOnKnownRoutes() {
    assertMethodNotAllowed(exchange("/payment", HttpMethod.PUT, new HttpHeaders(), null), "POST");
    assertMethodNotAllowed(exchange("/payment", HttpMethod.DELETE, new HttpHeaders(), null), "POST");
    assertMethodNotAllowed(
        exchange("/payment/" + UUID.randomUUID(), HttpMethod.POST, new HttpHeaders(), "{}"),
        "GET",
        "HEAD");
    assertMethodNotAllowed(
        exchange("/payment/" + UUID.randomUUID(), HttpMethod.PUT, new HttpHeaders(), null),
        "GET",
        "HEAD");
    assertMethodNotAllowed(exchange("/health", HttpMethod.PUT, new HttpHeaders(), null), "GET", "HEAD");
  }

  @Test
  void returnsMethodNotAllowedForOptionsOnKnownRoutesAndNotFoundOnUnknownRoutes() {
    assertMethodNotAllowed(exchange("/health", HttpMethod.OPTIONS, new HttpHeaders(), null), "GET", "HEAD");
    assertError(exchange("/unknown", HttpMethod.OPTIONS, new HttpHeaders(), null), 404, "ROUTE_NOT_FOUND", null);
    assertThat(exchange("/health", HttpMethod.OPTIONS, new HttpHeaders(), null)
        .getHeaders()
        .get(org.springframework.http.HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
        .isNull();
  }

  @Test
  void acceptsPaymentAndRetrievalWithoutCredentials() {
    ResponseEntity<String> created = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(100)));
    assertThat(created.getStatusCode().value()).isEqualTo(201);
    assertThat(created.getHeaders().get(org.springframework.http.HttpHeaders.WWW_AUTHENTICATE)).isNull();
    String id = jsonOf(created).get(FIELD_ID).asText();

    ResponseEntity<String> fetched = exchange("/payment/" + id, HttpMethod.GET, new HttpHeaders(), null);
    assertThat(fetched.getStatusCode().value()).isEqualTo(200);
    assertThat(fetched.getHeaders().get(org.springframework.http.HttpHeaders.WWW_AUTHENTICATE)).isNull();
  }

  @Test
  void returnsJsonContentTypeAndValidJsonBodies() {
    ResponseEntity<String> created = exchange("/payment", HttpMethod.POST, idempotencyKey(), toJson(validPaymentBody(100)));
    assertJsonContentType(created);
    jsonOf(created);

    ResponseEntity<String> notFound = exchange("/unknown", HttpMethod.GET, new HttpHeaders(), null);
    assertJsonContentType(notFound);
    assertError(notFound, 404, "ROUTE_NOT_FOUND", null);
  }
}
