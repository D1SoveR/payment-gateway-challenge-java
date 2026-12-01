package com.checkout.payment.gateway.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.checkout.payment.gateway.exception.CommonExceptionHandler;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@Tag("Unit")
@WebMvcTest(HealthController.class)
@Import(CommonExceptionHandler.class)
class HealthControllerTest {

  private static final MediaType HEALTH_JSON = MediaType.parseMediaType("application/json+health");

  @Autowired
  private MockMvc mockMvc;

  @Test
  void returnsPassWithTheHealthContentType() throws Exception {
    mockMvc.perform(get("/health"))
        .andExpect(status().isOk())
        .andExpect(content().contentType(HEALTH_JSON))
        .andExpect(content().string("{\"status\":\"pass\"}"))
        .andExpect(jsonPath("$.*", hasSize(1)))
        .andExpect(jsonPath("$.status").value("pass"));
  }

  @Test
  void headReturnsNoBodyWithContentLengthOfTheHealthBody() throws Exception {
    mockMvc.perform(head("/health"))
        .andExpect(status().isOk())
        .andExpect(content().contentType(HEALTH_JSON))
        .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "17"))
        .andExpect(content().string(""));
  }

  @Test
  void rejectsPostWithMethodNotAllowed() throws Exception {
    mockMvc.perform(post("/health")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(header().stringValues(HttpHeaders.ALLOW, "GET", "HEAD"))
        .andExpect(jsonPath("$.error").value("METHOD_NOT_ALLOWED"))
        .andExpect(jsonPath("$.message").isNotEmpty())
        .andExpect(jsonPath("$.details").doesNotExist());
  }

  @Test
  void rejectsOptionsWithMethodNotAllowed() throws Exception {
    mockMvc.perform(options("/health"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(header().stringValues(HttpHeaders.ALLOW, "GET", "HEAD"))
        .andExpect(jsonPath("$.error").value("METHOD_NOT_ALLOWED"))
        .andExpect(jsonPath("$.message").isNotEmpty())
        .andExpect(jsonPath("$.details").doesNotExist());
  }
}
