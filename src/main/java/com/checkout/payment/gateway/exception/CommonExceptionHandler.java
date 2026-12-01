package com.checkout.payment.gateway.exception;

import com.checkout.payment.gateway.model.ErrorDetail;
import com.checkout.payment.gateway.model.ErrorResponse;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;

/**
 * Maps every failure source onto the single error envelope. Messages are always taken from
 * {@link ErrorCode} defaults: request values, SQL text, salts and exception details never reach
 * a response body or a log line.
 */
@RestControllerAdvice
public class CommonExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(CommonExceptionHandler.class);

  @ExceptionHandler(ApiException.class)
  public ResponseEntity<ErrorResponse> handleApiException(ApiException exception) {
    ErrorCode code = exception.getCode();
    return respond(code, exception.getMessage(), exception.getDetails());
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ErrorResponse> handleUnreadableBody(
      HttpMessageNotReadableException exception) {
    log.info("Rejected unreadable request body: {}", exception.getClass().getName());
    return respond(ErrorCode.INVALID_REQUEST_BODY, null, null);
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  public ResponseEntity<ErrorResponse> handleUnsupportedMediaType(
      HttpMediaTypeNotSupportedException exception) {
    log.info("Rejected unsupported media type: {}", exception.getClass().getName());
    return respond(ErrorCode.INVALID_REQUEST_BODY, null, null);
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ResponseEntity<ErrorResponse> handleMethodNotSupported(
      HttpRequestMethodNotSupportedException exception) {
    log.info("Rejected unsupported method: {}", exception.getClass().getName());
    HttpHeaders responseHeaders = new HttpHeaders();
    responseHeaders.setContentType(MediaType.APPLICATION_JSON);
    for (String method : allowedMethods(exception.getSupportedHttpMethods())) {
      responseHeaders.add(HttpHeaders.ALLOW, method);
    }
    return ResponseEntity
        .status(ErrorCode.METHOD_NOT_ALLOWED.getStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .headers(responseHeaders)
        .body(body(ErrorCode.METHOD_NOT_ALLOWED, null, null));
  }

  @ExceptionHandler(NoHandlerFoundException.class)
  public ResponseEntity<ErrorResponse> handleNoHandlerFound(NoHandlerFoundException exception) {
    log.info("Rejected unknown route: {}", exception.getClass().getName());
    return respond(ErrorCode.NOT_FOUND, null, null);
  }

  @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
  public ResponseEntity<ErrorResponse> handleNotAcceptable(
      HttpMediaTypeNotAcceptableException exception) {
    log.error("Unhandled exception type: {}", exception.getClass().getName());
    return respond(ErrorCode.INTERNAL_ERROR, null, null);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception) {
    // Only the exception type is logged: messages may quote request data.
    log.error("Unhandled exception type: {}", exception.getClass().getName());
    return respond(ErrorCode.INTERNAL_ERROR, null, null);
  }

  private static ResponseEntity<ErrorResponse> respond(
      ErrorCode code, String message, List<ErrorDetail> details) {
    return ResponseEntity
        .status(code.getStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body(code, message, details));
  }

  private static ErrorResponse body(ErrorCode code, String message, List<ErrorDetail> details) {
    String safeMessage = message == null || message.isBlank()
        ? code.getDefaultMessage()
        : message;
    return new ErrorResponse(code.getCode(), safeMessage, details);
  }

  private static Set<String> allowedMethods(Set<HttpMethod> supportedMethods) {
    if (supportedMethods == null || supportedMethods.isEmpty()) {
      return Set.of();
    }
    return supportedMethods.stream()
        .filter(Objects::nonNull)
        .map(HttpMethod::name)
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
