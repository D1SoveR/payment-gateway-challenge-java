package com.checkout.payment.gateway.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Response being sent to the merchant upon encountering any errors with payment/history requests.
 *
 * @param error    Machine-stable error string
 * @param message  Human-readable message
 * @param details  For validation errors, list of failed validations
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(String error, String message, List<ErrorDetail> details) {}
