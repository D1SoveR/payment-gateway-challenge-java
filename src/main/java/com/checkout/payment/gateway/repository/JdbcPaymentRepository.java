package com.checkout.payment.gateway.repository;

import com.checkout.payment.gateway.model.PaymentRecord;
import com.checkout.payment.gateway.model.PaymentStatus;
import java.nio.ByteBuffer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.sqlite.SQLiteException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** Direct-SQL repository over the SQLite {@code payments} table. */
@Repository
public class JdbcPaymentRepository implements PaymentRepository {

  private static final String COLUMNS = "payment_id, idempotency_key, request_hash, requested_at, "
      + "status, card_suffix, expiry_month, expiry_year, currency, amount";

  private static final String INSERT_PENDING = "INSERT INTO payments (" + COLUMNS + ") "
      + "VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?)";

  private static final String SELECT_BY_ID =
      "SELECT " + COLUMNS + " FROM payments WHERE payment_id = ?";

  private static final String SELECT_BY_KEY =
      "SELECT " + COLUMNS + " FROM payments WHERE idempotency_key = ?";

  private static final String UPDATE_STATUS =
      "UPDATE payments SET status = ? WHERE payment_id = ? AND status IS NULL";

  private final JdbcTemplate jdbcTemplate;

  public JdbcPaymentRepository(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Override
  public void insertPending(PaymentRecord record) {
    if (record.status() != null) {
      throw new IllegalArgumentException("A pending payment must not carry a status");
    }

    PreparedStatementSetter setter = statement -> {
      statement.setBytes(1, toBytes(record.id()));
      statement.setString(2, record.idempotencyKey());
      statement.setString(3, record.requestHash());
      statement.setString(4, record.requestedAt().toString());
      statement.setString(5, record.cardSuffix());
      statement.setInt(6, record.expiryMonth());
      statement.setInt(7, record.expiryYear());
      statement.setString(8, record.currency());
      statement.setInt(9, record.amount());
    };

    try {
      jdbcTemplate.update(INSERT_PENDING, setter);
    } catch (RuntimeException failure) {
      throw translateDuplicateKey(failure);
    }
  }

  @Override
  public Optional<PaymentRecord> findById(UUID id) {
    List<PaymentRecord> rows = jdbcTemplate.query(SELECT_BY_ID, JdbcPaymentRepository::mapRow, toBytes(id));
    return rows.stream().findFirst();
  }

  @Override
  public Optional<PaymentRecord> findByIdempotencyKey(String idempotencyKey) {
    List<PaymentRecord> rows = jdbcTemplate.query(SELECT_BY_KEY, JdbcPaymentRepository::mapRow, idempotencyKey);
    return rows.stream().findFirst();
  }

  @Override
  public boolean updateStatus(UUID id, PaymentStatus status) {
    if (status == null) {
      throw new IllegalArgumentException("A final status is required");
    }
    return jdbcTemplate.update(UPDATE_STATUS, status.name(), toBytes(id)) == 1;
  }

  /**
   * In case of failures on inserting data for pending transaction, SQLite may throw a whole chain
   * of exceptions; this bit identifies if the error due to SQL unique constraints is anywhere in
   * the chain, and if so, throws an explicit "we already have the key" exception.
   * @param failure
   * @return
   */
  private static RuntimeException translateDuplicateKey(RuntimeException failure) {
    Throwable current = failure;
    while (current != null) {
      if (current instanceof SQLiteException sqliteException && isUniqueViolation(sqliteException)) {
        return new DuplicateIdempotencyKeyException(
            "Idempotency key already exists", sqliteException);
      }
      current = current.getCause();
    }
    return failure;
  }

  private static boolean isUniqueViolation(SQLiteException exception) {
    int resultCode = exception.getResultCode().code;
    String message = exception.getMessage();
    return resultCode == 19 // @see https://www.sqlite.org/rescode.html#constraint
        || resultCode == 2067 // @see https://www.sqlite.org/rescode.html#constraint_unique
        || (message != null && message.contains("UNIQUE constraint failed"));
  }

  private static PaymentRecord mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
    return new PaymentRecord(
        toUuid(resultSet.getBytes("payment_id")),
        resultSet.getString("idempotency_key"),
        resultSet.getString("request_hash"),
        Instant.parse(resultSet.getString("requested_at")),
        PaymentStatus.fromStored(resultSet.getString("status")),
        resultSet.getString("card_suffix"),
        resultSet.getInt("expiry_month"),
        resultSet.getInt("expiry_year"),
        resultSet.getString("currency"),
        resultSet.getInt("amount"));
  }

  private static byte[] toBytes(UUID id) {
    return ByteBuffer.allocate(16)
        .putLong(id.getMostSignificantBits())
        .putLong(id.getLeastSignificantBits())
        .array();
  }

  private static UUID toUuid(byte[] bytes) {
    ByteBuffer buffer = ByteBuffer.wrap(bytes);
    return new UUID(buffer.getLong(), buffer.getLong());
  }
}
