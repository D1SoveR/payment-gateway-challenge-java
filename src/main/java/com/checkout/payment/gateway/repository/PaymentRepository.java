package com.checkout.payment.gateway.repository;

import com.checkout.payment.gateway.model.PaymentRecord;
import com.checkout.payment.gateway.model.PaymentStatus;
import java.util.Optional;
import java.util.UUID;

/** Storage operations needed by the payment flows. */
public interface PaymentRepository {

  /**
   * Inserts a pending payment. The record's status must be {@code null}.
   *
   * @throws IllegalArgumentException when the record's status is not null
   * @throws DuplicateIdempotencyKeyException when the idempotency key already exists
   */
  void insertPending(PaymentRecord record);

  /**
   * Retrieve the payment record by its unique ID; used when the merchant requests details
   * of a specific payment made earlier.
   *
   * @param id  UUID representing that particular payment
   * @return    Record information if present, nothing otherwise
   */
  Optional<PaymentRecord> findById(UUID id);

  /**
   * Retrieve the payment record by matching idempotency key; used to check for potential
   * repeated requests for the same payment.
   *
   * @param idempotencyKey  Key representing a unique payment request
   * @return                Record information if present, nothing otherwise
   */
  Optional<PaymentRecord> findByIdempotencyKey(String idempotencyKey);

  /**
   * Sets a final status only while the stored status is still {@code null}.
   *
   * @return {@code true} when exactly one row changed
   */
  boolean updateStatus(UUID id, PaymentStatus status);
}
