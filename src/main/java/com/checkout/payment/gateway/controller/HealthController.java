package com.checkout.payment.gateway.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fixed health response. Only {@code GET} and {@code HEAD} are answered; every other method is
 * rejected with 405 response with an {@code Allow} header listing the supported methods.
 * Implements the IETF draft of for the health check endpoint, for structured messaging
 * later down the line.
 *
 * @see https://www.ietf.org/archive/id/draft-inadarei-api-health-check-06.txt
 */
@RestController
public class HealthController {

  private static final String BODY = "{\"status\":\"pass\"}";
  private static final MediaType HEALTH_JSON = MediaType.parseMediaType("application/json+health");

  @RequestMapping(
      value = "/health",
      method = {
          RequestMethod.GET,
          RequestMethod.HEAD,
          RequestMethod.POST,
          RequestMethod.PUT,
          RequestMethod.PATCH,
          RequestMethod.DELETE,
          RequestMethod.OPTIONS
      })
  public ResponseEntity<String> health(HttpServletRequest request) throws HttpRequestMethodNotSupportedException {

    ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
        .contentType(HEALTH_JSON)
        .contentLength(BODY.getBytes(StandardCharsets.UTF_8).length);

    String method = request.getMethod();

    if (HttpMethod.HEAD.matches(method)) {
      return builder.build();
    } else if (HttpMethod.GET.matches(method)) {
      return builder.body(BODY);
    }

    throw new HttpRequestMethodNotSupportedException(method, List.of(HttpMethod.GET.name(), HttpMethod.HEAD.name()));
  }
}
