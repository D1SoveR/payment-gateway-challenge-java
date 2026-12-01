package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
public abstract class E2ETestBase {

  protected static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String CURRENCY = "GBP";

  @Autowired
  protected TestRestTemplate restTemplate;

  @BeforeEach
  void configureRestTemplate() {
    RestTemplate delegate = restTemplate.getRestTemplate();
    delegate.setRequestFactory(new HttpComponentsClientHttpRequestFactory());
    delegate.setErrorHandler(new ResponseErrorHandler() {
      @Override
      public boolean hasError(ClientHttpResponse response) {
        return false;
      }

      @Override
      public void handleError(ClientHttpResponse response) {
        // The E2E tests assert on error responses (400/404/405/409/422/502/503), so no error may be thrown.
      }
    });
  }

  protected static final String FIELD_ID = "id";
  protected static final String FIELD_STATUS = "status";
  protected static final String FIELD_LAST_FOUR = "last_four_card_digits";
  protected static final String FIELD_EXPIRY_MONTH = "expiry_month";
  protected static final String FIELD_EXPIRY_YEAR = "expiry_year";
  protected static final String FIELD_CURRENCY = "currency";
  protected static final String FIELD_AMOUNT = "amount";
  protected static final String FIELD_CARD_NUMBER = "card_number";
  protected static final String FIELD_CVV = "cvv";

  protected static final List<String> PAYMENT_RESPONSE_FIELDS =
      List.of(FIELD_ID, FIELD_STATUS, FIELD_LAST_FOUR, FIELD_EXPIRY_MONTH, FIELD_EXPIRY_YEAR, FIELD_CURRENCY, FIELD_AMOUNT);

  protected ResponseEntity<String> exchange(String path, HttpMethod method, HttpHeaders headers, String body) {
    if (body != null) {
      headers.setContentType(MediaType.APPLICATION_JSON);
    }
    HttpEntity<String> entity = new HttpEntity<>(body, headers);
    return restTemplate.exchange(path, method, entity, String.class);
  }
  protected ResponseEntity<String> exchange(String path, HttpMethod method, String idempotencyKey, String body) {
    HttpHeaders headers = new HttpHeaders();
    if (idempotencyKey != null) {
      headers.set("Idempotency-Key", idempotencyKey);
    }
    return exchange(path, method, headers, body);
  }
  protected ResponseEntity<String> exchange(String path, HttpMethod method, String body) {
    return exchange(path, method, new HttpHeaders(), body);
  }

  protected static String toJson(Object value) {
    try {
      return OBJECT_MAPPER.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize test JSON body", e);
    }
  }

  protected static String idempotencyKey() {
    return UUID.randomUUID().toString();
  }

  protected static String cardNumberEndingWith(int lastDigit) {
    StringBuilder digits = new StringBuilder(16);
    for (int i = 0; i < 15; i++) {
      digits.append((char) ('0' + RANDOM.nextInt(10)));
    }
    digits.append(lastDigit);
    return digits.toString();
  }

  protected static String cvv() {
    return String.format("%04d", RANDOM.nextInt(10000));
  }

  protected Map<String, Object> validPaymentBody(int amount) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put(FIELD_CARD_NUMBER, cardNumberEndingWith(1));
    body.put("expiry_month", 12);
    body.put("expiry_year", LocalDate.now(ZoneOffset.UTC).getYear() + 3);
    body.put(FIELD_CURRENCY, CURRENCY);
    body.put(FIELD_AMOUNT, amount);
    body.put(FIELD_CVV, cvv());
    return body;
  }

  protected Map<String, Object> validPaymentBody(String cardNumber, int amount) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put(FIELD_CARD_NUMBER, cardNumber);
    body.put("expiry_month", 12);
    body.put("expiry_year", LocalDate.now(ZoneOffset.UTC).getYear() + 3);
    body.put(FIELD_CURRENCY, CURRENCY);
    body.put(FIELD_AMOUNT, amount);
    body.put(FIELD_CVV, cvv());
    return body;
  }

  protected JsonNode jsonOf(ResponseEntity<String> response) {
    String body = response.getBody();
    assertThat(body).as("JSON responses must not have an empty body").isNotNull();
    try {
      return OBJECT_MAPPER.readTree(body);
    } catch (Exception e) {
      throw new AssertionError("Response body is not valid JSON: " + body, e);
    }
  }

  protected void assertJsonContentType(ResponseEntity<String> response) {
    assertThat(response.getHeaders().getContentType()).as("JSON responses must declare a JSON content type").isNotNull();
    assertThat(response.getHeaders().getContentType().toString())
        .as("Unexpected content type")
        .isEqualTo(MediaType.APPLICATION_JSON_VALUE);
  }

  protected void assertError(ResponseEntity<String> response, int expectedStatus, String expectedError, Map<String, String> expectedDetails) {
    assertThat(response.getStatusCode().value()).as("Unexpected HTTP status").isEqualTo(expectedStatus);
    assertThat(response.getHeaders().getContentType()).as("Error responses must be JSON").isNotNull();
    assertThat(response.getHeaders().getContentType().toString())
        .as("Unexpected error content type")
        .isEqualTo(MediaType.APPLICATION_JSON_VALUE);
    JsonNode body = jsonOf(response);
    assertThat(body.isObject()).as("Error body must be a JSON object").isTrue();
    assertThat(body.has("error")).as("Error body must contain the machine-readable error code").isTrue();
    assertThat(body.get("error").asText()).as("Unexpected error code").isEqualTo(expectedError);
    assertThat(body.has("message")).as("Error body must contain a human-readable message").isTrue();
    if (expectedDetails != null) {
      assertThat(body.get("details").isArray()).as("Validation details must be an array").isTrue();
      // TODO: Iterate over each item of `expectedDetails` and assert that there is a matching entry in `details` property of the body
    } else {
      assertThat(body.has("details")).as("Non-validation errors must not carry field details").isFalse();
    }
  }

  protected void assertMethodNotAllowed(ResponseEntity<String> response, String... allowedMethods) {
    assertThat(response.getStatusCode().value()).as("Unsupported method must return 405").isEqualTo(405);
    List<String> allow = response.getHeaders().get(HttpHeaders.ALLOW);
    assertThat(allow).as("405 response must carry the Allow header").isNotNull();
    Set<String> allowed = new LinkedHashSet<>();
    allow.forEach(value -> allowed.add(value));
    assertThat(allowed).as("Allow header must list the supported methods").containsExactlyInAnyOrderElementsOf(List.of(allowedMethods));
  }

  protected void assertPaymentResponseBody(ResponseEntity<String> response, int expectedStatus, String expectedStatusText) {
    assertThat(response.getStatusCode().value()).as("Unexpected HTTP status").isEqualTo(expectedStatus);
    assertThat(response.getHeaders().getContentType()).as("Payment responses must be JSON").isNotNull();
    assertThat(response.getHeaders().getContentType().toString())
        .as("Unexpected payment content type")
        .isEqualTo(MediaType.APPLICATION_JSON_VALUE);
    JsonNode body = jsonOf(response);
    assertThat(body.isObject()).as("Payment response must be a JSON object").isTrue();
    Set<String> fields = new LinkedHashSet<>();
    body.fieldNames().forEachRemaining(name -> fields.add(name));
    assertThat(fields).as("Payment response must contain exactly the seven business fields").containsExactlyInAnyOrderElementsOf(PAYMENT_RESPONSE_FIELDS);
    assertThat(body.has(FIELD_CARD_NUMBER)).as("Payment response must not echo the full card number").isFalse();
    assertThat(body.has(FIELD_CVV)).as("Payment response must not echo the CVV").isFalse();
    assertThat(body.has("authorization_code")).as("Payment response must not echo the authorization code").isFalse();
    assertThat(body.has(FIELD_STATUS)).as("Payment response must contain the status").isTrue();
    assertThat(body.get(FIELD_STATUS).asText()).as("Unexpected payment status").isEqualTo(expectedStatusText);
  }
}
