package com.checkout.payment.gateway.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.checkout.payment.gateway.config.JacksonConfiguration;
import com.checkout.payment.gateway.model.ErrorDetail;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.NoHandlerFoundException;

class CommonExceptionHandlerTest {

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.standaloneSetup(new FailingController())
        .setControllerAdvice(new CommonExceptionHandler())
        .setMessageConverters(
            new MappingJackson2HttpMessageConverter(new JacksonConfiguration().objectMapper()))
        .build();
  }

  @Test
  void mapsApiExceptionToItsCodeAndStatus() throws Exception {
    mockMvc.perform(get("/test/api"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.error").value("PAYMENT_NOT_FOUND"))
        .andExpect(jsonPath("$.message").value(ErrorCode.PAYMENT_NOT_FOUND.getDefaultMessage()))
        .andExpect(jsonPath("$.details").doesNotExist());
  }

  @Test
  void keepsExplicitSafeMessageOfApiException() throws Exception {
    mockMvc.perform(get("/test/api-custom-message"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error").value("PAYMENT_IN_PROGRESS"))
        .andExpect(jsonPath("$.message").value("The payment is still being processed."));
  }

  @Test
  void returnsDetailsOnlyForValidationError() throws Exception {
    mockMvc.perform(get("/test/validation"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.message").value("The payment request is invalid."))
        .andExpect(jsonPath("$.details").isArray())
        .andExpect(jsonPath("$.details[0].field").value("card_number"))
        .andExpect(jsonPath("$.details[0].message").value("must be 14 to 19 numeric characters"))
        .andExpect(jsonPath("$.details[1].field").value("currency"));
  }

  @Test
  void mapsUnreadableBodyWithoutEchoingTheOffendingInput() throws Exception {
    MvcResult result = mockMvc.perform(get("/test/unreadable"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.error").value("INVALID_REQUEST_BODY"))
        .andExpect(jsonPath("$.message").isNotEmpty())
        .andExpect(jsonPath("$.details").doesNotExist())
        .andReturn();

    assertThat(result.getResponse().getContentAsString())
        .doesNotContain(FailingController.LEAKED_CARD_NUMBER)
        .doesNotContain("HttpMessageNotReadableException");
  }

  @Test
  void mapsUnsupportedMediaTypeToInvalidRequestBody() throws Exception {
    mockMvc.perform(get("/test/unsupported-media-type"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("INVALID_REQUEST_BODY"))
        .andExpect(jsonPath("$.message").isNotEmpty())
        .andExpect(jsonPath("$.details").doesNotExist());
  }

  @Test
  void mapsMethodNotSupportedTo405WithAllowHeader() throws Exception {
    mockMvc.perform(get("/test/method"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(header().stringValues(HttpHeaders.ALLOW, "GET", "HEAD"))
        .andExpect(jsonPath("$.error").value("METHOD_NOT_ALLOWED"))
        .andExpect(jsonPath("$.message").isNotEmpty())
        .andExpect(jsonPath("$.details").doesNotExist());
  }

  @Test
  void mapsUnknownRouteTo404NotFound() throws Exception {
    mockMvc.perform(get("/test/no-handler"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.error").value("NOT_FOUND"))
        .andExpect(jsonPath("$.message").isNotEmpty())
        .andExpect(jsonPath("$.details").doesNotExist());
  }

  @Test
  void mapsNotAcceptableToInternalError() throws Exception {
    mockMvc.perform(get("/test/not-acceptable"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").isNotEmpty())
        .andExpect(jsonPath("$.details").doesNotExist());
  }

  @Test
  void mapsUnexpectedExceptionToInternalErrorWithoutLeakingInternals() throws Exception {
    MvcResult result = mockMvc.perform(get("/test/boom"))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.error").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("An unexpected error occurred."))
        .andExpect(jsonPath("$.details").doesNotExist())
        .andReturn();

    String body = result.getResponse().getContentAsString();
    assertThat(body)
        .doesNotContain("IllegalStateException")
        .doesNotContain("Exception")
        .doesNotContain("SELECT")
        .doesNotContain("salt")
        .doesNotContain("\tat ");
  }

  @Test
  void errorCodeCarriesStableCodeAndStatus() {
    assertThat(ErrorCode.VALIDATION_ERROR.getCode()).isEqualTo("VALIDATION_ERROR");
    assertThat(ErrorCode.VALIDATION_ERROR.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(ErrorCode.IDEMPOTENCY_KEY_CONFLICT.getStatus())
        .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    assertThat(ErrorCode.BANK_ERROR.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
  }

  @RestController
  @RequestMapping("/test")
  static class FailingController {

    static final String LEAKED_CARD_NUMBER = "4111111111111111";

    @GetMapping("/api")
    Object api() {
      throw new ApiException(ErrorCode.PAYMENT_NOT_FOUND);
    }

    @GetMapping("/api-custom-message")
    Object apiCustomMessage() {
      throw new ApiException(ErrorCode.PAYMENT_IN_PROGRESS,
          ErrorCode.PAYMENT_IN_PROGRESS.getDefaultMessage());
    }

    @GetMapping("/validation")
    Object validation() {
      throw ApiException.validation(List.of(
          new ErrorDetail("card_number", "must be 14 to 19 numeric characters"),
          new ErrorDetail("currency", "must be one of GBP, USD, EUR")));
    }

    @GetMapping("/unreadable")
    Object unreadable() {
      throw new HttpMessageNotReadableException(
          "JSON parse error: " + LEAKED_CARD_NUMBER, (HttpInputMessage) null);
    }

    @GetMapping("/unsupported-media-type")
    Object unsupportedMediaType() throws Exception {
      throw new HttpMediaTypeNotSupportedException("text/plain is not supported");
    }

    @GetMapping("/method")
    Object method() throws Exception {
      throw new HttpRequestMethodNotSupportedException("POST", List.of("GET", "HEAD"));
    }

    @GetMapping("/no-handler")
    Object noHandler() throws Exception {
      throw new NoHandlerFoundException("GET", "/unknown", HttpHeaders.EMPTY);
    }

    @GetMapping("/not-acceptable")
    Object notAcceptable() throws Exception {
      throw new HttpMediaTypeNotAcceptableException("no acceptable representation");
    }

    @GetMapping("/boom")
    Object boom() {
      throw new IllegalStateException(
          "SELECT * FROM payments failed; salt=super-secret; card=" + LEAKED_CARD_NUMBER);
    }
  }
}
