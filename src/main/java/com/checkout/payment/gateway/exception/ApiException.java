package com.checkout.payment.gateway.exception;

import com.checkout.payment.gateway.model.ErrorDetail;
import java.util.List;

/**
 * Exception class specifically for raising known early exit scenarios for the payment gateway
 * (such as validation errors, idempotency conflicts, and the like); handlers respond with
 * specific HTTP code and content for these.
 */
public class ApiException extends RuntimeException {

  private final ErrorCode code;
  private final List<ErrorDetail> details;

  public ApiException(ErrorCode code) {
    this(code, code.getDefaultMessage(), null);
  }
  public ApiException(ErrorCode code, String message) {
    this(code, message, null);
  }
  public ApiException(ErrorCode code, String message, List<ErrorDetail> details) {
    super(message);
    this.code = code;
    this.details = details;
  }

  public static ApiException validation(List<ErrorDetail> details) {
    return new ApiException(ErrorCode.VALIDATION_ERROR,
        ErrorCode.VALIDATION_ERROR.getDefaultMessage(), details);
  }

  public ErrorCode getCode() {
    return code;
  }
  public List<ErrorDetail> getDetails() {
    return details;
  }

}
