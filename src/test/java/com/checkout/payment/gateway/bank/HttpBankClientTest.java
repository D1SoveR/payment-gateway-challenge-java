package com.checkout.payment.gateway.bank;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.config.GatewayProperties;
import com.checkout.payment.gateway.model.BankPaymentRequest;
import com.checkout.payment.gateway.support.TestPayments;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("Unit")
class HttpBankClientTest {

  private static final String AUTHORIZATION_CODE = "code-123";
  private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(2);

  private final AtomicInteger attempts = new AtomicInteger();
  private final AtomicReference<String> method = new AtomicReference<>();
  private final AtomicReference<String> path = new AtomicReference<>();
  private final AtomicReference<String> contentType = new AtomicReference<>();
  private final AtomicReference<String> body = new AtomicReference<>();

  private HttpServer server;
  private ExecutorService executor;

  @AfterEach
  void stopStub() {
    if (server != null) {
      server.stop(0);
      server = null;
    }
    if (executor != null) {
      executor.shutdownNow();
      executor = null;
    }
  }

  @Test
  void authorizedResponseIsClassifiedAndCarriesTheCode() throws IOException {
    String url = startStub(200, "{\"authorized\":true,\"authorization_code\":\""
        + AUTHORIZATION_CODE + "\"}");

    BankResult result = client(url, DEFAULT_READ_TIMEOUT).send(request());

    assertThat(result.kind()).isEqualTo(BankResult.Kind.AUTHORIZED);
    assertThat(result.authorizationCode()).isEqualTo(AUTHORIZATION_CODE);
    assertThat(attempts).hasValue(1);
  }

  @Test
  void declinedResponseIsClassified() throws IOException {
    String url = startStub(200, "{\"authorized\":false,\"authorization_code\":\"\"}");

    BankResult result = client(url, DEFAULT_READ_TIMEOUT).send(request());

    assertThat(result.kind()).isEqualTo(BankResult.Kind.DECLINED);
    assertThat(attempts).hasValue(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"authorized\":null}",
      "{}",
      "",
      "not json",
      "{\"authorized\":\"maybe\"}"
  })
  void unusableTwoHundredResponseIsAnError(String responseBody) throws IOException {
    String url = startStub(200, responseBody);

    BankResult result = client(url, DEFAULT_READ_TIMEOUT).send(request());

    assertThat(result.kind()).isEqualTo(BankResult.Kind.ERROR);
    assertThat(attempts).hasValue(1);
  }

  @ParameterizedTest
  @CsvSource({
      "503, UNAVAILABLE",
      "400, ERROR",
      "500, ERROR"
  })
  void errorStatusIsClassified(int status, BankResult.Kind expected) throws IOException {
    String url = startStub(status, "");

    BankResult result = client(url, DEFAULT_READ_TIMEOUT).send(request());

    assertThat(result.kind()).isEqualTo(expected);
    assertThat(attempts).hasValue(1);
  }

  @Test
  void refusedConnectionIsUnavailable() throws IOException {
    String url = startStub(200, "{\"authorized\":true}");
    server.stop(0);
    server = null;

    BankResult result = client(url, DEFAULT_READ_TIMEOUT).send(request());

    assertThat(result.kind()).isEqualTo(BankResult.Kind.UNAVAILABLE);
    // The connection was refused before the stub could see the request.
    assertThat(attempts).hasValue(0);
  }

  @Test
  void readTimeoutIsUnavailableAndDoesNotHang() throws IOException {
    String url = startStub(200, "{\"authorized\":true}", 1_500);

    BankResult result = client(url, Duration.ofMillis(200)).send(request());

    assertThat(result.kind()).isEqualTo(BankResult.Kind.UNAVAILABLE);
    assertThat(attempts).hasValue(1);
  }

  @Test
  void requestIsPostedOnceWithFiveSnakeCaseFields() throws IOException {
    String url = startStub(200, "{\"authorized\":false,\"authorization_code\":\"\"}");
    BankPaymentRequest request = new BankPaymentRequest(
        TestPayments.cardNumberEndingWith(2), "04/2027", "GBP", 1_000, TestPayments.cvv());

    BankResult result = client(url, DEFAULT_READ_TIMEOUT).send(request);

    assertThat(result.kind()).isEqualTo(BankResult.Kind.DECLINED);
    assertThat(attempts).hasValue(1);
    assertThat(method.get()).isEqualTo("POST");
    assertThat(path.get()).isEqualTo("/payments");
    assertThat(contentType.get()).startsWith("application/json");

    JsonNode json = new ObjectMapper().readTree(body.get());
    List<String> fields = new ArrayList<>();
    json.fieldNames().forEachRemaining(fields::add);
    assertThat(fields).containsExactlyInAnyOrder(
        "card_number", "expiry_date", "currency", "amount", "cvv");
    assertThat(json.get("card_number").asText()).isEqualTo(request.cardNumber());
    assertThat(json.get("expiry_date").asText()).isEqualTo("04/2027");
    assertThat(json.get("currency").asText()).isEqualTo("GBP");
    assertThat(json.get("amount").asInt()).isEqualTo(1_000);
    assertThat(json.get("cvv").asText()).isEqualTo(request.cvv());
  }

  @Test
  void resultToStringDoesNotRevealTheAuthorizationCode() {
    assertThat(BankResult.authorized(AUTHORIZATION_CODE).toString())
        .isEqualTo("BankResult{kind=AUTHORIZED}")
        .doesNotContain(AUTHORIZATION_CODE);
  }

  private static BankPaymentRequest request() {
    return new BankPaymentRequest(
        TestPayments.cardNumberEndingWith(1), "12/2027", "GBP", 100, TestPayments.cvv());
  }

  private static HttpBankClient client(String url, Duration readTimeout) {
    GatewayProperties properties = new GatewayProperties();
    properties.getBank().setUrl(url);
    properties.getBank().setConnectTimeout(Duration.ofSeconds(1));
    properties.getBank().setReadTimeout(readTimeout);
    return new HttpBankClient(properties);
  }

  private String startStub(int status, String responseBody) throws IOException {
    return startStub(status, responseBody, 0);
  }

  private String startStub(int status, String responseBody, long delayMillis) throws IOException {
    return startStub(exchange -> {
      if (delayMillis > 0) {
        sleep(delayMillis);
      }
      byte[] bytes = responseBody == null ? new byte[0] : responseBody.getBytes(UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
      if (bytes.length == 0) {
        exchange.close();
      } else {
        try (OutputStream out = exchange.getResponseBody()) {
          out.write(bytes);
        }
      }
    });
  }

  private String startStub(HttpHandler handler) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    executor = Executors.newCachedThreadPool();
    server.setExecutor(executor);
    server.createContext("/payments", exchange -> {
      attempts.incrementAndGet();
      capture(exchange);
      handler.handle(exchange);
    });
    server.start();
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/payments";
  }

  private void capture(HttpExchange exchange) throws IOException {
    method.set(exchange.getRequestMethod());
    path.set(exchange.getRequestURI().getPath());
    contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
    body.set(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
    }
  }
}
