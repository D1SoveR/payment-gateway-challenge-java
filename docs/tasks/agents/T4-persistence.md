# T4 — Persistence: SQLite repository

## Goal

Direct-SQL repository over SQLite for the four operations the flows need, plus a fake repository for
service tests. No Spring context required for the tests.

## Files

### `repository/DuplicateIdempotencyKeyException.java`
Unchecked marker for a unique-constraint violation on `idempotency_key`.

### `repository/PaymentRepository.java`
```java
void insertPending(PaymentRecord record);          // status must be null; throws DuplicateIdempotencyKeyException
Optional<PaymentRecord> findById(UUID id);
Optional<PaymentRecord> findByIdempotencyKey(String idempotencyKey);
boolean updateStatus(UUID id, PaymentStatus status); // true when exactly one row changed
```

### `repository/JdbcPaymentRepository.java`
`@Repository`, constructor takes `JdbcTemplate`. Bound parameters only; no string concatenation of
request values.

- `insertPending`: `INSERT INTO payments (payment_id, idempotency_key, request_hash, requested_at,
  status, card_suffix, expiry_month, expiry_year, currency, amount) VALUES (?,?,?,?,NULL,?,?,?,?,?)`.
  Reject a non-null `record.status()` with `IllegalArgumentException` (a pending row must be
  pending). Catch `org.sqlite.SQLiteException`; translate result code 19 / 2067 or a message
  containing `UNIQUE constraint failed` into `DuplicateIdempotencyKeyException`; rethrow anything
  else.
- UUID ↔ storage: 16 bytes via `ByteBuffer.allocate(16).putLong(msb).putLong(lsb)`, read back with
  `new UUID(buffer.getLong(), buffer.getLong())`.
- `requested_at`: `Instant.toString()` on write, `Instant.parse` on read.
- `status`: `setNull(Types.VARCHAR)` on insert; on read `PaymentStatus.fromStored(value)` where a
  `null` column yields `null`.
- `updateStatus`: `UPDATE payments SET status = ? WHERE payment_id = ? AND status IS NULL`, return
  `jdbcTemplate.update(...) == 1`. Reject a null status argument.

## Tests

### `support/InMemoryPaymentRepository.java`
Test fake implementing `PaymentRepository` with a `LinkedHashMap<UUID, PaymentRecord>`, insertion
order preserved, call counters (`insertCalls`, `updateCalls`, `findByKeyCalls`), the same
duplicate-key behaviour, and a `failNextInsertWithDuplicateKey()` toggle so T6 can simulate the
insert race. Shared with `service/PaymentServiceTest`.

### `repository/JdbcPaymentRepositoryTest.java`
Each test builds a temp-file database (`@TempDir` + `jdbc:sqlite:<path>`), runs `schema.sql`, and
constructs `new JdbcPaymentRepository(new JdbcTemplate(new DriverManagerDataSource(url)))`.

Assert:
- insert then `findById` round-trips every business column, returns `null` status, and preserves a
  suffix with a leading zero (for example `0123`).
- `findByIdempotencyKey` finds the row; an unknown key returns empty; lookup is case-sensitive.
- a second insert with the same key throws `DuplicateIdempotencyKeyException` and leaves one row.
- `updateStatus` to `Authorized` returns `true`; a second call to `Declined` returns `false` and
  leaves `Authorized`.
- `updateStatus` for an unknown UUID returns `false`.
- `SELECT length(payment_id) FROM payments` is 16.
- `requested_at` is unchanged by the status update.
- `PRAGMA table_info(payments)` contains no `card_number`, `cvv`, or `authorization_code` column.

## Done when

`./gradlew test --tests '*JdbcPaymentRepositoryTest*'` passes and the test output contains no
committed card data.
