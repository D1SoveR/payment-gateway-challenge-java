package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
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
    // Apache HttpClient 5 retries a POST once on HTTP 503/429 by default; that would re-send the
    // request, and a pending replay would then surface 409 PAYMENT_IN_PROGRESS instead of the
    // original 503.
    delegate.setRequestFactory(new HttpComponentsClientHttpRequestFactory(
        HttpClients.custom().disableAutomaticRetries().build()));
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

  @BeforeAll
  public static void bankSimulatorStart() throws InterruptedException {
    String containerTool = findContainerTool();
    runCommand(containerTool, "compose", "up", "-d");
    waitForBankSimulator();
  }

  @AfterAll
  public static void bankSimulatorStop() throws InterruptedException {
    String containerTool = findContainerTool();
    runCommand(containerTool, "compose", "down");

    int i = 10;
    while (i-- > 0) {
      String output = runCommand(containerTool, "container", "ls", "-a");
      if (!output.contains(BANK_SIMULATOR_CONTAINER)) { return; }
      Thread.sleep(1000);
    }
  }

  private static final String BANK_SIMULATOR_URL = "http://localhost:8080/";
  private static final String BANK_SIMULATOR_CONTAINER = "bank_simulator";
  private static final Duration BANK_SIMULATOR_STARTUP_TIMEOUT = Duration.ofSeconds(10);

  /**
   * Determines which of the container runners are available in the environment,
   * for automatically starting and stopping the bank simulator used in the E2E tests.
   * Throws if neither can be found; we leave the simulator operation to the user then.
   *
   * @return  Command that can be used to run the simulator container
   */
  private static String findContainerTool() {
    if (commandSucceeds("podman", "compose", "version")) { return "podman"; }
    if (commandSucceeds("docker", "compose", "version")) { return "docker"; }
    String message = "bank simulator needs to be started manually: neither podman nor docker is available";
    System.err.println(message);
    return Assertions.fail(message);
  }

  /** Returns true if the command can be started and exits with code 0. */
  private static boolean commandSucceeds(String... command) {
    try {
      Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
      process.getInputStream().readAllBytes(); // drain output to avoid blocking the child; read until it ends
      return process.waitFor() == 0;
    } catch (IOException e) {
      return false; // command not found or cannot be executed
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /** Runs the command, returning its combined output; throws if it cannot run or exits non-zero. */
  private static String runCommand(String... command) {
    try {
      Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
      String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8); // read until it ends
      int exitCode = process.waitFor();
      if (exitCode != 0) {
        throw new IllegalStateException(
            "Command failed with exit code " + exitCode + ": " + String.join(" ", command) + "\n" + output);
      }
      return output;
    } catch (IOException e) {
      throw new IllegalStateException("Failed to run command: " + String.join(" ", command), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while running command: " + String.join(" ", command), e);
    }
  }

  /** Waits until an HTTP request to the bank simulator resolves; any reply counts, result is unimportant. */
  private static void waitForBankSimulator() throws InterruptedException {
    HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    HttpRequest request = HttpRequest.newBuilder(URI.create(BANK_SIMULATOR_URL))
        .timeout(Duration.ofSeconds(2)).GET().build();
    long deadline = System.nanoTime() + BANK_SIMULATOR_STARTUP_TIMEOUT.toNanos();
    while (true) {
      try {
        client.send(request, HttpResponse.BodyHandlers.discarding());
        return; // something replied; result unimportant
      } catch (IOException e) {
        if (System.nanoTime() >= deadline) {
          throw new IllegalStateException("bank simulator did not respond on " + BANK_SIMULATOR_URL, e);
        }
        Thread.sleep(500);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted while waiting for bank simulator", e);
      }
    }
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
