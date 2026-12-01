package com.checkout.payment.gateway.service;

import com.checkout.payment.gateway.bank.BankClient;
import com.checkout.payment.gateway.bank.BankResult;
import com.checkout.payment.gateway.bank.BankResult.Kind;
import com.checkout.payment.gateway.exception.ApiException;
import com.checkout.payment.gateway.exception.ErrorCode;
import com.checkout.payment.gateway.hashing.RequestHasher;
import com.checkout.payment.gateway.model.BankPaymentRequest;
import com.checkout.payment.gateway.model.PaymentRecord;
import com.checkout.payment.gateway.model.PaymentRequest;
import com.checkout.payment.gateway.model.PaymentResponse;
import com.checkout.payment.gateway.model.PaymentStatus;
import com.checkout.payment.gateway.repository.DuplicateIdempotencyKeyException;
import com.checkout.payment.gateway.repository.PaymentRepository;
import com.checkout.payment.gateway.validator.PaymentRequestValidator;
import java.time.Clock;
import java.util.UUID;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.springframework.stereotype.Service;

/**
 * Orchestrates the creation and retrieval flows: validate, hash, resolve idempotency, persist pending,
 * call the bank, then persist the final status.
 */
@Service
public class PaymentService {

  private final PaymentRequestValidator validator;
  private final RequestHasher hasher;
  private final PaymentRepository repository;
  private final BankClient bankClient;
  private final IdempotencyResolver resolver;
  private final Clock clock;
  private final Tracer tracer;

  public PaymentService(
      PaymentRequestValidator validator,
      RequestHasher hasher,
      PaymentRepository repository,
      BankClient bankClient,
      Clock clock,
      OpenTelemetry openTelemetry) {
    this.validator = validator;
    this.hasher = hasher;
    this.repository = repository;
    this.bankClient = bankClient;
    this.resolver = new IdempotencyResolver();
    this.clock = clock;
    this.tracer = openTelemetry.getTracer("com.checkout.payment.gateway");
  }

  public PaymentCreationResult create(PaymentRequest request, String idempotencyKey) {

    validator.validateIdempotencyKey(idempotencyKey);
    validator.validate(request);

    String hash = hasher.hash(request);

    // Matches on the existing idempotency key result either in 201 "All is well" if there's a full
    // match (effectively repeated same request), in 409 if the existing transaction is still ongoing,
    // or in 422 if the key has been used for a _different_ transaction.
    PaymentRecord existing = repository.findByIdempotencyKey(idempotencyKey).orElse(null);
    if (existing != null) {
      return resolveExisting(existing, hash);
    }

    PaymentRecord pending = new PaymentRecord(
        UUID.randomUUID(),
        idempotencyKey,
        hash,
        clock.instant(),
        null,
        request.getCardSuffix(),
        request.getExpiryMonth(),
        request.getExpiryYear(),
        request.getCurrency(),
        request.getAmount());

    try {
      repository.insertPending(pending);
    } catch (DuplicateIdempotencyKeyException duplicate) {
      PaymentRecord raced = repository.findByIdempotencyKey(idempotencyKey).orElse(null);
      if (raced == null) {
        throw new ApiException(ErrorCode.INTERNAL_ERROR);
      }
      return resolveExisting(raced, hash);
    }

    BankPaymentRequest bankRequest = new BankPaymentRequest(
        request.getCardNumber(),
        String.format("%02d/%04d", request.getExpiryMonth(), request.getExpiryYear()),
        request.getCurrency(),
        request.getAmount(),
        request.getCvv());

    BankResult result = sendRequestToBank(bankRequest);
    PaymentStatus status = finalStatus(result);

    if (!repository.updateStatus(pending.id(), status)) {
      PaymentRecord stored = repository.findById(pending.id())
          .orElseThrow(() -> new ApiException(ErrorCode.INTERNAL_ERROR));
      if (stored.isPending()) {
        throw new ApiException(ErrorCode.INTERNAL_ERROR);
      }
      return new PaymentCreationResult(PaymentResponse.from(stored), false);
    }

    PaymentRecord finalRecord = repository.findById(pending.id())
        .orElseThrow(() -> new ApiException(ErrorCode.INTERNAL_ERROR));
    return new PaymentCreationResult(PaymentResponse.from(finalRecord), false);
  }

  public PaymentResponse get(UUID id) {
    PaymentRecord record = repository.findById(id)
        .orElseThrow(() -> new ApiException(ErrorCode.PAYMENT_NOT_FOUND));
    if (record.isPending()) {
      throw new ApiException(ErrorCode.PAYMENT_IN_PROGRESS);
    }
    return PaymentResponse.from(record);
  }

  private PaymentCreationResult resolveExisting(PaymentRecord existing, String hash) {
    IdempotencyResolver.Decision decision = resolver.decide(existing, hash);
    return switch (decision) {
      case REPLAY -> new PaymentCreationResult(PaymentResponse.from(existing), true);
      case CONFLICT -> throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
      case IN_PROGRESS -> throw new ApiException(ErrorCode.PAYMENT_IN_PROGRESS);
      case NEW -> throw new ApiException(ErrorCode.INTERNAL_ERROR);
    };
  }

  /**
   * Makes the payment request to the bank; the call is wrapped in an OpenTelemetry span
   * in order to have the duration of the request measured, along with the details of the request
   * being authorised or declined.
   *
   * @param bankRequest  The payment request details
   * @return             Results of the call; bank reply, or failure to connect
   */
  private BankResult sendRequestToBank(BankPaymentRequest bankRequest) {

    Span span = tracer.spanBuilder("PaymentService.sendRequestToBank")
        .setSpanKind(SpanKind.INTERNAL)
        .setParent(Context.current())
        .startSpan();

    try (Scope ignored = span.makeCurrent()) {
      BankResult result = bankClient.send(bankRequest);
      span.setStatus(
          result.kind() == Kind.AUTHORIZED ? StatusCode.OK : StatusCode.ERROR,
          result.kind().name());
      return result;
    } catch (RuntimeException exception) {
      span.recordException(exception);
      span.setStatus(StatusCode.ERROR, exception.getClass().getSimpleName());
      throw exception;
    } finally {
      span.end();
    }

  }

  private PaymentStatus finalStatus(BankResult result) {
    return switch (result.kind()) {
      case AUTHORIZED -> PaymentStatus.Authorized;
      case DECLINED -> PaymentStatus.Declined;
      case UNAVAILABLE -> throw new ApiException(ErrorCode.BANK_UNAVAILABLE);
      case ERROR -> throw new ApiException(ErrorCode.BANK_ERROR);
    };
  }
}
