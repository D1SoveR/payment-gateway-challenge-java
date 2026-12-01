package com.checkout.payment.gateway.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "gateway")
public class GatewayProperties {

  /**
   * Value used to ensure the hashing of the request in storage is not easily reproducible
   * from key components. The hashes are used for ensuring we don't have conflicts when
   * using idempotency keys.
   */
  private String hashSalt;

  /**
   * Currencies in which the payments are supported; currently a fixed list of ones that
   * use two decimal places' precision.
   */
  private List<String> currencies = new ArrayList<>(List.of("GBP", "USD", "EUR"));

  /**
   * Connection details for accessing the acquiring bank and sending off payment requests.
   */
  private Bank bank = new Bank();

  public String getHashSalt() { return hashSalt; }
  public void setHashSalt(String hashSalt) { this.hashSalt = hashSalt; }

  public List<String> getCurrencies() { return currencies; }
  public void setCurrencies(List<String> currencies) { this.currencies = currencies; }

  public Bank getBank() { return bank; }
  public void setBank(Bank bank) { this.bank = bank; }

  public static class Bank {

    private String url;
    private Duration connectTimeout = Duration.ofSeconds(2);
    private Duration readTimeout = Duration.ofSeconds(5);

    public String getUrl() {
      return url;
    }
    public void setUrl(String url) {
      this.url = url;
    }

    public Duration getConnectTimeout() {
      return connectTimeout;
    }
    public void setConnectTimeout(Duration connectTimeout) {
      this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
      return readTimeout;
    }
    public void setReadTimeout(Duration readTimeout) {
      this.readTimeout = readTimeout;
    }

  }
}
