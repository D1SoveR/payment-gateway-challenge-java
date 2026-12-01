package com.checkout.payment.gateway.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.checkout.payment.gateway.model.PaymentRecord;
import com.checkout.payment.gateway.model.PaymentStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Unit")
class IdempotencyResolverTest {

  private static final String HASH = "a".repeat(64);
  private static final Instant REQUESTED_AT = Instant.parse("2026-12-01T10:00:00Z");

  private final IdempotencyResolver resolver = new IdempotencyResolver();

  private static PaymentRecord row(PaymentStatus status, String hash) {
    return new PaymentRecord(
        UUID.randomUUID(),
        "key-1",
        hash,
        REQUESTED_AT,
        status,
        "1234",
        12,
        2027,
        "GBP",
        100);
  }

  @Test
  void absentRowIsNew() {
    assertThat(resolver.decide(null, HASH)).isEqualTo(IdempotencyResolver.Decision.NEW);
  }

  @Test
  void differentHashConflictsEvenWhenTheRowIsPending() {
    PaymentRecord existing = row(null, HASH);
    assertThat(resolver.decide(existing, "b".repeat(64)))
        .isEqualTo(IdempotencyResolver.Decision.CONFLICT);
  }

  @Test
  void differentHashConflictsEvenWhenTheRowIsFinal() {
    PaymentRecord existing = row(PaymentStatus.Authorized, HASH);
    assertThat(resolver.decide(existing, "b".repeat(64)))
        .isEqualTo(IdempotencyResolver.Decision.CONFLICT);
  }

  @Test
  void equalHashOnPendingRowIsInProgress() {
    assertThat(resolver.decide(row(null, HASH), HASH))
        .isEqualTo(IdempotencyResolver.Decision.IN_PROGRESS);
  }

  @Test
  void equalHashOnAuthorizedRowReplays() {
    assertThat(resolver.decide(row(PaymentStatus.Authorized, HASH), HASH))
        .isEqualTo(IdempotencyResolver.Decision.REPLAY);
  }

  @Test
  void equalHashOnDeclinedRowReplays() {
    assertThat(resolver.decide(row(PaymentStatus.Declined, HASH), HASH))
        .isEqualTo(IdempotencyResolver.Decision.REPLAY);
  }

  @Test
  void hashComparisonIsExact() {
    PaymentRecord existing = row(PaymentStatus.Authorized, HASH);
    String oneCharacterDifferent = "a".repeat(63) + "b";
    assertThat(resolver.decide(existing, oneCharacterDifferent))
        .isEqualTo(IdempotencyResolver.Decision.CONFLICT);
  }
}
