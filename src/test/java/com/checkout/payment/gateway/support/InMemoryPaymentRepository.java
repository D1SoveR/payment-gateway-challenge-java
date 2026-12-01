package com.checkout.payment.gateway.support;

import com.checkout.payment.gateway.model.PaymentRecord;
import com.checkout.payment.gateway.model.PaymentStatus;
import com.checkout.payment.gateway.repository.DuplicateIdempotencyKeyException;
import com.checkout.payment.gateway.repository.PaymentRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Hand-written repository double for service tests. Rows keep insertion order and the counters
 * let a test assert orchestration without touching a database.
 */
public class InMemoryPaymentRepository implements PaymentRepository {

  private final Map<UUID, PaymentRecord> paymentsById = new LinkedHashMap<>();

  private int insertCalls;
  private int updateCalls;
  private int findByKeyCalls;
  private boolean failNextInsertWithDuplicateKey;

  @Override
  public void insertPending(PaymentRecord record) {
    insertCalls++;
    if (failNextInsertWithDuplicateKey) {
      failNextInsertWithDuplicateKey = false;
      throw new DuplicateIdempotencyKeyException("Simulated duplicate idempotency key");
    }
    if (record.status() != null) {
      throw new IllegalArgumentException("A pending payment must not carry a status");
    }
    boolean keyExists = paymentsById.values().stream()
        .anyMatch(existing -> existing.idempotencyKey().equals(record.idempotencyKey()));
    if (keyExists) {
      throw new DuplicateIdempotencyKeyException("Idempotency key already exists");
    }
    paymentsById.put(record.id(), record);
  }

  @Override
  public Optional<PaymentRecord> findById(UUID id) {
    return Optional.ofNullable(paymentsById.get(id));
  }

  @Override
  public Optional<PaymentRecord> findByIdempotencyKey(String idempotencyKey) {
    findByKeyCalls++;
    return paymentsById.values().stream()
        .filter(record -> record.idempotencyKey().equals(idempotencyKey))
        .findFirst();
  }

  @Override
  public boolean updateStatus(UUID id, PaymentStatus status) {
    updateCalls++;
    if (status == null) {
      throw new IllegalArgumentException("A final status is required");
    }
    PaymentRecord existing = paymentsById.get(id);
    if (existing == null || !existing.isPending()) {
      return false;
    }
    paymentsById.put(id, withStatus(existing, status));
    return true;
  }

  /** Rows in insertion order. */
  public List<PaymentRecord> findAll() {
    return List.copyOf(paymentsById.values());
  }

  public int insertCalls() {
    return insertCalls;
  }

  public int updateCalls() {
    return updateCalls;
  }

  public int findByKeyCalls() {
    return findByKeyCalls;
  }

  /** Makes the next {@link #insertPending(PaymentRecord)} fail as if another writer won the race. */
  public void failNextInsertWithDuplicateKey() {
    this.failNextInsertWithDuplicateKey = true;
  }

  private static PaymentRecord withStatus(PaymentRecord record, PaymentStatus status) {
    return new PaymentRecord(
        record.id(),
        record.idempotencyKey(),
        record.requestHash(),
        record.requestedAt(),
        status,
        record.cardSuffix(),
        record.expiryMonth(),
        record.expiryYear(),
        record.currency(),
        record.amount());
  }
}
