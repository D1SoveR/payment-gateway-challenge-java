package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

@Tag("E2E")
class HealthEndpointE2ETest extends E2ETestBase {

  @Test
  void returnsHealthStatusPass() throws Exception {
    ResponseEntity<String> response = exchange("/health", HttpMethod.GET, new HttpHeaders(), null);

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(response.getHeaders().getContentType()).isNotNull();
    assertThat(response.getHeaders().getContentType().toString())
        .as("Unexpected content type")
        .isEqualTo("application/json+health");
    JsonNode json = jsonOf(response);
    assertThat(json.isObject()).isTrue();
    assertThat(json.get(FIELD_STATUS).asText()).isEqualTo("pass");
  }

  @Test
  void rejectsNonGetOrHeadMethodsOnHealth() {
    assertMethodNotAllowed(exchange("/health", HttpMethod.POST, new HttpHeaders(), "{}"), "GET", "HEAD");
    assertMethodNotAllowed(exchange("/health", HttpMethod.PUT, new HttpHeaders(), "{}"), "GET", "HEAD");
    assertMethodNotAllowed(exchange("/health", HttpMethod.PATCH, new HttpHeaders(), "{}"), "GET", "HEAD");
    assertMethodNotAllowed(exchange("/health", HttpMethod.DELETE, new HttpHeaders(), "{}"), "GET", "HEAD");
    assertMethodNotAllowed(exchange("/health", HttpMethod.OPTIONS, new HttpHeaders(), null), "GET", "HEAD");
  }
}
