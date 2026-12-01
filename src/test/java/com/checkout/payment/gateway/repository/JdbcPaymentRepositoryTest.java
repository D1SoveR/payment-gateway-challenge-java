package com.checkout.payment.gateway.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.checkout.payment.gateway.model.PaymentRecord;
import com.checkout.payment.gateway.model.PaymentStatus;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

@Tag("Unit")
class JdbcPaymentRepositoryTest {

  private static final String HASH = "0123456789abcdef".repeat(4);
  private static final Instant REQUESTED_AT = Instant.parse("2026-12-01T10:00:00Z");

  @TempDir
  Path tempDir;

  private JdbcTemplate jdbcTemplate;
  private JdbcPaymentRepository repository;

  @BeforeEach
  void setUp() {
    DriverManagerDataSource dataSource =
        new DriverManagerDataSource("jdbc:sqlite:" + tempDir.resolve("payments.db"));
    new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
    jdbcTemplate = new JdbcTemplate(dataSource);
    repository = new JdbcPaymentRepository(jdbcTemplate);
  }

  @Test
  void insertPendingThenFindByIdRoundTripsEveryColumn() {
    PaymentRecord record = pendingRecord("key-round-trip", "0123");

    repository.insertPending(record);

    PaymentRecord stored = repository.findById(record.id()).orElseThrow();
    assertThat(stored.id()).isEqualTo(record.id());
    assertThat(stored.idempotencyKey()).isEqualTo("key-round-trip");
    assertThat(stored.requestHash()).isEqualTo(HASH);
    assertThat(stored.requestedAt()).isEqualTo(REQUESTED_AT);
    assertThat(stored.status()).isNull();
    assertThat(stored.isPending()).isTrue();
    assertThat(stored.cardSuffix()).isEqualTo("0123");
    assertThat(stored.expiryMonth()).isEqualTo(4);
    assertThat(stored.expiryYear()).isEqualTo(2027);
    assertThat(stored.currency()).isEqualTo("GBP");
    assertThat(stored.amount()).isEqualTo(1050);
  }

  @Test
  void findByIdReturnsEmptyForUnknownId() {
    assertThat(repository.findById(UUID.randomUUID())).isEmpty();
  }

  @Test
  void findByIdempotencyKeyFindsTheRow() {
    PaymentRecord record = pendingRecord("key-lookup", "1234");
    repository.insertPending(record);

    Optional<PaymentRecord> stored = repository.findByIdempotencyKey("key-lookup");

    assertThat(stored).isPresent();
    assertThat(stored.orElseThrow().id()).isEqualTo(record.id());
  }

  @Test
  void findByIdempotencyKeyReturnsEmptyForUnknownKey() {
    assertThat(repository.findByIdempotencyKey("no-such-key")).isEmpty();
  }

  @Test
  void findByIdempotencyKeyIsCaseSensitive() {
    repository.insertPending(pendingRecord("CaseSensitive-Key", "1234"));

    assertThat(repository.findByIdempotencyKey("CaseSensitive-Key")).isPresent();
    assertThat(repository.findByIdempotencyKey("casesensitive-key")).isEmpty();
  }

  @Test
  void duplicateIdempotencyKeyIsRejectedAndLeavesOneRow() {
    repository.insertPending(pendingRecord("duplicate-key", "1234"));
    PaymentRecord second = pendingRecord("duplicate-key", "5678");

    assertThatThrownBy(() -> repository.insertPending(second))
        .isInstanceOf(DuplicateIdempotencyKeyException.class);

    assertThat(rowCount()).isEqualTo(1);
  }

  @Test
  void insertPendingRejectsANonPendingRecord() {
    PaymentRecord finalRecord = new PaymentRecord(
        UUID.randomUUID(), "already-final", HASH, REQUESTED_AT, PaymentStatus.Authorized,
        "1234", 4, 2027, "GBP", 1050);

    assertThatThrownBy(() -> repository.insertPending(finalRecord))
        .isInstanceOf(IllegalArgumentException.class);

    assertThat(rowCount()).isZero();
  }

  @Test
  void updateStatusSetsAFinalStatusOnce() {
    PaymentRecord record = pendingRecord("key-update", "1234");
    repository.insertPending(record);

    assertThat(repository.updateStatus(record.id(), PaymentStatus.Authorized)).isTrue();
    assertThat(repository.findById(record.id()).orElseThrow().status())
        .isEqualTo(PaymentStatus.Authorized);

    assertThat(repository.updateStatus(record.id(), PaymentStatus.Declined)).isFalse();
    assertThat(repository.findById(record.id()).orElseThrow().status())
        .isEqualTo(PaymentStatus.Authorized);
  }

  @Test
  void updateStatusReturnsFalseForUnknownId() {
    assertThat(repository.updateStatus(UUID.randomUUID(), PaymentStatus.Authorized)).isFalse();
  }

  @Test
  void updateStatusRejectsANullStatus() {
    PaymentRecord record = pendingRecord("key-null-status", "1234");
    repository.insertPending(record);

    assertThatThrownBy(() -> repository.updateStatus(record.id(), null))
        .isInstanceOf(IllegalArgumentException.class);

    assertThat(repository.findById(record.id()).orElseThrow().isPending()).isTrue();
  }

  @Test
  void paymentIdIsStoredAsSixteenBytes() {
    repository.insertPending(pendingRecord("key-blob", "1234"));

    Integer length =
        jdbcTemplate.queryForObject("SELECT length(payment_id) FROM payments", Integer.class);

    assertThat(length).isEqualTo(16);
  }

  @Test
  void statusUpdateDoesNotChangeRequestedAt() {
    PaymentRecord record = pendingRecord("key-timestamp", "1234");
    repository.insertPending(record);
    String before = requestedAtColumn();

    repository.updateStatus(record.id(), PaymentStatus.Declined);

    assertThat(requestedAtColumn()).isEqualTo(before);
  }

  @Test
  void paymentsTableContainsNoCardDataColumns() {
    List<String> columns =
        jdbcTemplate.query("PRAGMA table_info(payments)", (rs, row) -> rs.getString("name"));

    assertThat(columns).doesNotContain("card_number", "pan", "cvv", "authorization_code");
  }

  private int rowCount() {
    Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payments", Integer.class);
    return count == null ? 0 : count;
  }

  private String requestedAtColumn() {
    return jdbcTemplate.queryForObject("SELECT requested_at FROM payments", String.class);
  }

  private static PaymentRecord pendingRecord(String idempotencyKey, String cardSuffix) {
    return new PaymentRecord(
        UUID.randomUUID(),
        idempotencyKey,
        HASH,
        REQUESTED_AT,
        null,
        cardSuffix,
        4,
        2027,
        "GBP",
        1050);
  }
}
