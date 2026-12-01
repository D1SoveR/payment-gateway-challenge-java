package com.checkout.payment.gateway.controller;

import com.checkout.payment.gateway.exception.ApiException;
import com.checkout.payment.gateway.exception.ErrorCode;
import com.checkout.payment.gateway.model.PaymentRequest;
import com.checkout.payment.gateway.model.PaymentResponse;
import com.checkout.payment.gateway.service.PaymentCreationResult;
import com.checkout.payment.gateway.service.PaymentService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.opentelemetry.api.trace.Span;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Payment routes. The controller only translates HTTP to service calls: validation, idempotency
 * and bank behaviour all live in the service layer, and the response DTO never carries card data.
 */
@RestController
public class PaymentController {

  private final PaymentService paymentService;
  private final ObjectMapper objectMapper;

  public PaymentController(PaymentService paymentService, ObjectMapper objectMapper) {
    this.paymentService = paymentService;
    this.objectMapper = objectMapper;
  }

  @PostMapping("/payment")
  public ResponseEntity<PaymentResponse> create(
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @RequestBody PaymentRequest request) {
    PaymentCreationResult result = paymentService.create(request, idempotencyKey);

    // Register whether we've made an actual request, or replayed the prior result;
    // this allows us to build metrics to see how often we deal with requests being sent multiple times.
    Span span = Span.current();
    if (span != null) {
      span.setAttribute("cko.payment.idempotency", result.replay() ? "replay" : "request");
    }

    return ResponseEntity.status(HttpStatus.CREATED)
        .contentType(MediaType.APPLICATION_JSON)
        .body(result.response());
  }

  @RequestMapping(
      value = "/payment",
      method = {
          RequestMethod.GET,
          RequestMethod.HEAD,
          RequestMethod.PUT,
          RequestMethod.PATCH,
          RequestMethod.DELETE,
          RequestMethod.OPTIONS
      })
  public ResponseEntity<PaymentResponse> rejectCreateMethod(HttpServletRequest request) throws HttpRequestMethodNotSupportedException {
    throw new HttpRequestMethodNotSupportedException(request.getMethod(), List.of(HttpMethod.POST.name()));
  }

  @RequestMapping(
      value = "/payment/{id}",
      method = {
          RequestMethod.GET,
          RequestMethod.HEAD,
          RequestMethod.POST,
          RequestMethod.PUT,
          RequestMethod.PATCH,
          RequestMethod.DELETE,
          RequestMethod.OPTIONS
      })
  public ResponseEntity<?> get(
      @PathVariable("id") String id,
      HttpServletRequest request) throws HttpRequestMethodNotSupportedException {

    // If not one of supported methods, return 405 before doing any lookups
    // (rather than checking method matches once at the end).
    String method = request.getMethod();
    if (!HttpMethod.GET.matches(method) && !HttpMethod.HEAD.matches(method)) {
      throw new HttpRequestMethodNotSupportedException(
          method, List.of(HttpMethod.GET.name(), HttpMethod.HEAD.name()));
    }

    UUID paymentId = parsePaymentId(id);
    PaymentResponse response = paymentService.get(paymentId);

    ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_JSON)
        .contentLength(jsonLength(response));

    if (HttpMethod.HEAD.matches(method)) {
      return builder.build();
    } else {
      return builder.body(response);
    }
  }

  private static UUID parsePaymentId(String value) {
    UUID parsed;
    try {
      parsed = UUID.fromString(value);
    } catch (IllegalArgumentException exception) {
      throw new ApiException(ErrorCode.INVALID_PAYMENT_ID);
    }
    if (!parsed.toString().equalsIgnoreCase(value)) {
      throw new ApiException(ErrorCode.INVALID_PAYMENT_ID);
    }
    return parsed;
  }

  private int jsonLength(PaymentResponse response) {
    try {
      return objectMapper.writeValueAsBytes(response).length;
    } catch (JsonProcessingException exception) {
      throw new ApiException(ErrorCode.INTERNAL_ERROR);
    }
  }
}
