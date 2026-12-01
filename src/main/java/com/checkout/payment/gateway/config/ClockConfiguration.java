package com.checkout.payment.gateway.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfiguration {

  /**
   * Clock instance used by the payment gateway for all kinds of time measurements and comparisons.
   * Extracted into explicit method so that it can be easily overridden when needed (configuration
   * for different locales, and fixed clock for tests).
   *
   * @return  Clock instance used throughout the payment gateway
   */
  @Bean
  public Clock clock() { return Clock.systemUTC(); }

}
