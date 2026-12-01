package com.checkout.payment.gateway.hashing;

import com.checkout.payment.gateway.config.GatewayProperties;
import com.checkout.payment.gateway.model.PaymentRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * Builds the salted canonical form of a payment request and digests it with SHA-256. The canonical
 * string and the digest are never logged; the output is 64 lowercase hex characters.
 */
@Component
public class RequestHasher {

  private final GatewayProperties properties;

  public RequestHasher(GatewayProperties properties) {
    this.properties = properties;
  }

  public String hash(PaymentRequest request) {
    String canonical = properties.getHashSalt()
        + "|" + request.getCardNumber()
        + "|" + String.format("%02d/%d", request.getExpiryMonth(), request.getExpiryYear())
        + "|" + request.getCvv()
        + "|" + request.getCurrency()
        + "|" + request.getAmount();
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hashed = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hashed);
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 is not available", exception);
    }
  }
}
