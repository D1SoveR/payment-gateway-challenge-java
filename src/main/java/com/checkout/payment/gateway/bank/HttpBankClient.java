package com.checkout.payment.gateway.bank;

import com.checkout.payment.gateway.config.GatewayProperties;
import com.checkout.payment.gateway.model.BankPaymentRequest;
import com.checkout.payment.gateway.model.BankPaymentResponse;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * Sends one payment attempt to the acquiring bank and classifies the observation. There is no retry:
 * the simulator decides the outcome.
 */
@Component
public class HttpBankClient implements BankClient {

  private static final Logger LOGGER = LoggerFactory.getLogger(HttpBankClient.class);

  private final RestTemplate restTemplate;
  private final String url;

  @Autowired
  public HttpBankClient(GatewayProperties properties) {
    this(
        properties.getBank().getUrl(),
        properties.getBank().getConnectTimeout(),
        properties.getBank().getReadTimeout());
  }

  HttpBankClient(String url, Duration connectTimeout, Duration readTimeout) {
    this.url = url;
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(toMillis(connectTimeout));
    requestFactory.setReadTimeout(toMillis(readTimeout));

    this.restTemplate = new RestTemplate(requestFactory);
    this.restTemplate.setMessageConverters(
        List.of(new MappingJackson2HttpMessageConverter(bankObjectMapper())));
  }

  @Override
  public BankResult send(BankPaymentRequest request) {

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<BankPaymentRequest> entity = new HttpEntity<>(request, headers);

    BankResult result;

    try {

      ResponseEntity<BankPaymentResponse> response =
          restTemplate.postForEntity(url, entity, BankPaymentResponse.class);
      result = classify(response.getBody());
      LOGGER.debug("Bank attempt outcome={}", result.kind());

    } catch (HttpStatusCodeException exception) {

      int status = exception.getStatusCode().value();
      result = status == 503
          ? BankResult.unavailable()
          : BankResult.error();
      LOGGER.debug("Bank attempt outcome={} status={}", result.kind(), status);

    } catch (ResourceAccessException exception) {

      LOGGER.debug("Bank attempt outcome={} io={}", BankResult.Kind.UNAVAILABLE,
          exception.getClass().getSimpleName());
      result = BankResult.unavailable();

    } catch (RestClientException exception) {

      LOGGER.debug("Bank attempt outcome={} client={}", BankResult.Kind.ERROR,
          exception.getClass().getSimpleName());
      result = BankResult.error();

    }

    return result;
  }

  /**
   * Given the result of the successful call to the bank, check the result of the request
   * (payment allowed to go through, or declined), and return the appropriate result.
   *
   * @param body  Contents of the response from the bank
   * @return      Result resolving either to successful or failed payment attempt
   */
  private static BankResult classify(BankPaymentResponse body) {
    if (body == null || body.authorized() == null) {
      return BankResult.error();
    }
    return body.authorized()
        ? BankResult.authorized(body.authorizationCode())
        : BankResult.declined();
  }

  private static int toMillis(Duration timeout) {
    return timeout == null ? 0 : Math.toIntExact(timeout.toMillis());
  }

  /**
   * A local mapper, deliberately separate from the application mapper (third party vendor may have
   * different policies on what kind of JSON is takes in and puts out).
   */
  private static ObjectMapper bankObjectMapper() {
    ObjectMapper mapper = new ObjectMapper();
    mapper.setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    return mapper;
  }
}
