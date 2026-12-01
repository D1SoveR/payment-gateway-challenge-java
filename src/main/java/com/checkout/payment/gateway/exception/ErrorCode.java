package com.checkout.payment.gateway.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

  VALIDATION_ERROR("VALIDATION_ERROR", HttpStatus.BAD_REQUEST,
      "The payment request is invalid."),
  INVALID_REQUEST_BODY("INVALID_REQUEST_BODY", HttpStatus.BAD_REQUEST,
      "The request body is not readable."),
  INVALID_PAYMENT_ID("INVALID_PAYMENT_ID", HttpStatus.BAD_REQUEST,
      "The payment id is not a valid UUID."),
  INVALID_IDEMPOTENCY_KEY("INVALID_IDEMPOTENCY_KEY", HttpStatus.BAD_REQUEST,
      "The idempotency key is invalid."),
  IDEMPOTENCY_KEY_CONFLICT("IDEMPOTENCY_KEY_CONFLICT", HttpStatus.UNPROCESSABLE_ENTITY,
      "The idempotency key has already been used with different payment details."),
  PAYMENT_IN_PROGRESS("PAYMENT_IN_PROGRESS", HttpStatus.CONFLICT,
      "The payment is still being processed."),
  PAYMENT_NOT_FOUND("PAYMENT_NOT_FOUND", HttpStatus.NOT_FOUND,
      "The payment was not found."),
  NOT_FOUND("NOT_FOUND", HttpStatus.NOT_FOUND,
      "The requested resource was not found."),
  METHOD_NOT_ALLOWED("METHOD_NOT_ALLOWED", HttpStatus.METHOD_NOT_ALLOWED,
      "The HTTP method is not supported for this resource."),
  BANK_UNAVAILABLE("BANK_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
      "The bank is currently unavailable."),
  BANK_ERROR("BANK_ERROR", HttpStatus.BAD_GATEWAY,
      "The bank returned an unexpected response."),
  INTERNAL_ERROR("INTERNAL_ERROR", HttpStatus.INTERNAL_SERVER_ERROR,
      "An unexpected error occurred.");

  private final String code;
  private final HttpStatus status;
  private final String defaultMessage;

  ErrorCode(String code, HttpStatus status, String defaultMessage) {
    this.code = code;
    this.status = status;
    this.defaultMessage = defaultMessage;
  }

  public String getCode() {
    return code;
  }
  public HttpStatus getStatus() {
    return status;
  }
  public String getDefaultMessage() {
    return defaultMessage;
  }

}
