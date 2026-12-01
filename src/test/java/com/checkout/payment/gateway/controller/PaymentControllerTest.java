package com.checkout.payment.gateway.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.checkout.payment.gateway.config.JacksonConfiguration;
import com.checkout.payment.gateway.exception.CommonExceptionHandler;
import com.checkout.payment.gateway.exception.ErrorCode;
import com.checkout.payment.gateway.model.PaymentRequest;
import com.checkout.payment.gateway.model.PaymentResponse;
import com.checkout.payment.gateway.model.PaymentStatus;
import com.checkout.payment.gateway.service.PaymentCreationResult;
import com.checkout.payment.gateway.service.PaymentService;
import com.checkout.payment.gateway.support.TestPayments;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@Tag("Unit")
@WebMvcTest(PaymentController.class)
@Import({CommonExceptionHandler.class, JacksonConfiguration.class})
class PaymentControllerTest {

  private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
  private static final Set<String> RESPONSE_FIELDS = new LinkedHashSet<>(Set.of(
      "id",
      "status",
      "last_four_card_digits",
      "expiry_month",
      "expiry_year",
      "currency",
      "amount"));

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private ObjectMapper objectMapper;

  @MockBean
  private PaymentService paymentService;

  @Test
  void createsPaymentWith201AndTheSevenResponseFields() throws Exception {
    PaymentResponse response = paymentResponse();
    when(paymentService.create(any(PaymentRequest.class), any()))
        .thenReturn(new PaymentCreationResult(response, false));

    MvcResult result = mockMvc.perform(post("/payment")
            .header(IDEMPOTENCY_KEY_HEADER, "new-key")
            .contentType(MediaType.APPLICATION_JSON)
            .content(requestBody()))
        .andExpect(status().isCreated())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.id").value(response.id().toString()))
        .andExpect(jsonPath("$.status").value("Authorized"))
        .andExpect(jsonPath("$.last_four_card_digits").value(response.lastFourCardDigits()))
        .andExpect(jsonPath("$.expiry_month").value(response.expiryMonth()))
        .andExpect(jsonPath("$.expiry_year").value(response.expiryYear()))
        .andExpect(jsonPath("$.currency").value(response.currency()))
        .andExpect(jsonPath("$.amount").value(response.amount()))
        .andReturn();

    assertThat(fieldNames(result))
        .as("Payment response must carry exactly the seven business fields")
        .containsExactlyInAnyOrderElementsOf(RESPONSE_FIELDS);
  }

  @Test
  void returns201WithTheSameBodyForAnIdempotentReplay() throws Exception {
    PaymentResponse response = paymentResponse();
    when(paymentService.create(any(PaymentRequest.class), any()))
        .thenReturn(new PaymentCreationResult(response, true));

    mockMvc.perform(post("/payment")
            .header(IDEMPOTENCY_KEY_HEADER, "replayed-key")
            .contentType(MediaType.APPLICATION_JSON)
            .content(requestBody()))
        .andExpect(status().isCreated())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.id").value(response.id().toString()))
        .andExpect(jsonPath("$.status").value("Authorized"))
        .andExpect(jsonPath("$.last_four_card_digits").value(response.lastFourCardDigits()));
  }

  @Test
  void passesTheIdempotencyKeyToTheServiceUnchanged() throws Exception {
    when(paymentService.create(any(PaymentRequest.class), any()))
        .thenReturn(new PaymentCreationResult(paymentResponse(), false));
    String oddKey = "a/b+c.d-e\\f0123456789";

    mockMvc.perform(post("/payment")
            .header(IDEMPOTENCY_KEY_HEADER, oddKey)
            .contentType(MediaType.APPLICATION_JSON)
            .content(requestBody()))
        .andExpect(status().isCreated());

    ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
    verify(paymentService).create(any(PaymentRequest.class), keyCaptor.capture());
    assertThat(keyCaptor.getValue()).isEqualTo(oddKey);
  }

  @Test
  void passesNullWhenTheIdempotencyKeyHeaderIsMissing() throws Exception {
    when(paymentService.create(any(PaymentRequest.class), any()))
        .thenReturn(new PaymentCreationResult(paymentResponse(), false));

    mockMvc.perform(post("/payment")
            .contentType(MediaType.APPLICATION_JSON)
            .content(requestBody()))
        .andExpect(status().isCreated());

    ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
    verify(paymentService).create(any(PaymentRequest.class), keyCaptor.capture());
    assertThat(keyCaptor.getValue()).isNull();
  }

  @ParameterizedTest
  @MethodSource("canonicalPaymentIds")
  void retrievesPaymentForCanonicalUuidInAnyCase(String suppliedId) throws Exception {
    UUID id = UUID.fromString(suppliedId);
    PaymentResponse response = paymentResponse(id);
    when(paymentService.get(id)).thenReturn(response);

    MvcResult result = mockMvc.perform(get("/payment/{id}", suppliedId))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.id").value(response.id().toString()))
        .andExpect(jsonPath("$.status").value("Authorized"))
        .andExpect(jsonPath("$.last_four_card_digits").value(response.lastFourCardDigits()))
        .andExpect(jsonPath("$.expiry_month").value(response.expiryMonth()))
        .andExpect(jsonPath("$.expiry_year").value(response.expiryYear()))
        .andExpect(jsonPath("$.currency").value(response.currency()))
        .andExpect(jsonPath("$.amount").value(response.amount()))
        .andReturn();

    assertThat(fieldNames(result)).containsExactlyInAnyOrderElementsOf(RESPONSE_FIELDS);
  }

  @ParameterizedTest
  @MethodSource("malformedPaymentIds")
  void rejectsMalformedPaymentIdsWithInvalidPaymentIdError(String malformedId) throws Exception {
    mockMvc.perform(get("/payment/{id}", malformedId))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.error").value("INVALID_PAYMENT_ID"))
        .andExpect(jsonPath("$.message").value(ErrorCode.INVALID_PAYMENT_ID.getDefaultMessage()))
        .andExpect(jsonPath("$.details").doesNotExist());

    verifyNoInteractions(paymentService);
  }

  @Test
  void headReturnsEmptyBodyWithTheContentLengthOfTheGetResponse() throws Exception {
    UUID id = UUID.randomUUID();
    when(paymentService.get(id)).thenReturn(paymentResponse(id));

    MvcResult getResult = mockMvc.perform(get("/payment/{id}", id))
        .andExpect(status().isOk())
        .andReturn();
    int expectedLength = getResult.getResponse().getContentAsByteArray().length;

    mockMvc.perform(head("/payment/{id}", id))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(header().string(HttpHeaders.CONTENT_LENGTH,
            String.valueOf(expectedLength)))
        .andExpect(content().string(""));
  }

  private static Stream<String> canonicalPaymentIds() {
    UUID id = UUID.randomUUID();
    return Stream.of(id.toString(), id.toString().toUpperCase());
  }

  private static Stream<String> malformedPaymentIds() {
    UUID id = UUID.randomUUID();
    return Stream.of(
        "not-a-uuid",
        "123",
        "1-1-1-1-1",
        id.toString().replace("-", ""),
        id.toString().replaceFirst("-", ""));
  }

  private static PaymentResponse paymentResponse() {
    return paymentResponse(UUID.randomUUID());
  }

  private static PaymentResponse paymentResponse(UUID id) {
    String cardNumber = TestPayments.cardNumberEndingWith(1);
    String lastFour = cardNumber.substring(cardNumber.length() - 4);
    return new PaymentResponse(id, PaymentStatus.Authorized, lastFour, 12, 2027, "GBP", 100);
  }

  private static String requestBody() {
    return TestPayments.toJson(TestPayments.validRequest());
  }

  private Set<String> fieldNames(MvcResult result) throws Exception {
    JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
    Set<String> names = new LinkedHashSet<>();
    body.fieldNames().forEachRemaining(names::add);
    return names;
  }
}
