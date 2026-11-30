# Storage Specification

Storage is SQLite with a small schema and direct SQL, as decided in `docs/draft/storage.md`. The challenge permits a test-double repository, but the draft deliberately chooses SQLite; the trade-off is simpler deployment at the cost of local-write performance and resilience. This is recorded as NFR-008 and decision D-01.

This document is normative for persistence. It is intentionally narrower than a general database design: only the fields required by the draft and the challenge's response contract are stored.

## Storage technology

| Item | Decision | Source |
| --- | --- | --- |
| Engine | SQLite | Draft `storage.md` introduction |
| Access | Direct SQL; no ORM | Draft `storage.md` introduction |
| Deployment | Local file; no database server | Draft `storage.md` introduction |
| Schema management | Idempotent DDL at startup; no migration framework | Proposal OQ-23 |
| Payment identifier | 16-byte UUID primary key | Draft `storage.md` "Contents" |
| Hash | Salted SHA-256, 64 lowercase hex characters | Draft `storage.md` "Hashing"; proposal OQ-21 |
| Timestamp | ISO-8601 UTC text | Proposal OQ-23 |

The database file path is configurable. The proposed default is a local file such as `payments.db` in the working directory; tests should use an isolated temporary file or an in-memory database. The exact default is unresolved in OQ-23.

## Schema

### `payments` table

| Column | SQLite type | Nullable | Key / constraint | Description | Requirement |
| --- | --- | --- | --- | --- | --- |
| `payment_id` | `BLOB` | No | `PRIMARY KEY`; `CHECK(length(payment_id) = 16)` | 16-byte UUID; converted to/from the canonical UUID string at the API boundary | FR-017, FR-044 |
| `idempotency_key` | `TEXT` | No | `UNIQUE`; `CHECK(length(idempotency_key) BETWEEN 1 AND 32)` | Exact caller-supplied key; case-sensitive, not trimmed | FR-029, FR-047, FR-053 |
| `request_hash` | `TEXT` | No | `CHECK(length(request_hash) = 64)` | Salted SHA-256 of the canonical payment components, lowercase hex | FR-042 |
| `requested_at` | `TEXT` | No | Indexed | Time the request was received/persisted, ISO-8601 UTC | FR-045 |
| `status` | `TEXT` | Yes | `CHECK(status IN ('Authorized','Declined'))`; `NULL` means pending | Final bank outcome; null until the bank replies | FR-002, FR-003, FR-046 |
| `card_suffix` | `TEXT` | No | `CHECK(length(card_suffix) = 4 AND card_suffix GLOB '[0-9][0-9][0-9][0-9]')` | Last four digits; text preserves leading zeros | FR-013, FR-040 |
| `expiry_month` | `INTEGER` | No | `CHECK(expiry_month BETWEEN 1 AND 12)` | Card expiry month | FR-007, FR-012 |
| `expiry_year` | `INTEGER` | No | `CHECK(expiry_year BETWEEN 1000 AND 9999)` | Four-digit card expiry year; proposal OQ-08 | FR-008, FR-012 |
| `currency` | `TEXT` | No | `CHECK(length(currency) = 3)` | Three-character ISO 4217 code; application enforces the supported set | FR-009, FR-012 |
| `amount` | `INTEGER` | No | No positivity check under the proposed OQ-09 default | Minor currency units, unchanged from the request | FR-010, FR-049 |

No other columns are permitted. In particular, there is no `card_number`, `pan`, `cvv`, `authorization_code`, `cardholder_name`, billing address, or raw request-body column.

### DDL

```sql
CREATE TABLE IF NOT EXISTS payments (
    payment_id      BLOB    NOT NULL PRIMARY KEY
                            CHECK (length(payment_id) = 16),
    idempotency_key TEXT    NOT NULL UNIQUE
                            CHECK (length(idempotency_key) BETWEEN 1 AND 32),
    request_hash    TEXT    NOT NULL
                            CHECK (length(request_hash) = 64),
    requested_at    TEXT    NOT NULL,
    status          TEXT    NULL
                            CHECK (status IN ('Authorized', 'Declined')),
    card_suffix     TEXT    NOT NULL
                            CHECK (length(card_suffix) = 4
                                   AND card_suffix GLOB '[0-9][0-9][0-9][0-9]'),
    expiry_month    INTEGER NOT NULL
                            CHECK (expiry_month BETWEEN 1 AND 12),
    expiry_year     INTEGER NOT NULL
                            CHECK (expiry_year BETWEEN 1000 AND 9999),
    currency        TEXT    NOT NULL
                            CHECK (length(currency) = 3),
    amount          INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_payments_requested_at
    ON payments (requested_at);
```

Notes:

- SQLite's `UNIQUE` constraint creates the index used for idempotency-key lookup.
- The primary key supplies the index used for retrieval by UUID.
- `CHECK` constraints are defence in depth; application validation remains authoritative for the exact messages and HTTP status.
- `status` is nullable by design. A `CHECK` expression evaluating to `NULL` is accepted by SQLite, which is how the pending state is represented.
- The `currency` check deliberately validates only length, not the supported set, so changing the configured three-code set does not require a schema change.
- The `amount` check deliberately does not enforce positivity under the proposed OQ-09 default; if a positive-amount rule is chosen, add application validation and a schema check.
- `expiry_year` is stored as an integer; formatting to `MM/YYYY` for the bank is an application concern.

### Example row

The values below are illustrative; the hash is not a real hash and no card data is present.

| Column | Example |
| --- | --- |
| `payment_id` | 16-byte UUID binary |
| `idempotency_key` | `7c9e6679-7425-40de-944b-e07fc1f90ae7` |
| `request_hash` | `0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef` |
| `requested_at` | `2026-11-30T12:34:56.789Z` |
| `status` | `Authorized` |
| `card_suffix` | `1234` |
| `expiry_month` | `4` |
| `expiry_year` | `2027` |
| `currency` | `GBP` |
| `amount` | `100` |

## Initialization and migration

1. On startup, the application opens the configured SQLite database and executes the `CREATE TABLE IF NOT EXISTS` and `CREATE INDEX IF NOT EXISTS` statements.
2. Initialization MUST be idempotent: starting the application twice against the same file succeeds and preserves existing rows (FR-055).
3. No external schema step, database server, or migration framework is required.
4. If the schema changes during development, the developer should add an idempotent `ALTER TABLE` step or recreate the local database. Versioned migrations are out of scope for the challenge.
5. The database file SHOULD be excluded from source control because it contains payment records.

If the database cannot be opened or initialised, the application MUST fail fast rather than silently serving requests with no persistence (FR-055). The exact startup failure behaviour is not specified by the sources; it is recorded as a low-impact item in OQ-23.

## Repository operations

The repository exposes the smallest set of operations needed by the flows. All statements use bound parameters; no request value is concatenated into SQL.

### 1. Insert a pending payment

```sql
INSERT INTO payments (
    payment_id, idempotency_key, request_hash, requested_at,
    status, card_suffix, expiry_month, expiry_year, currency, amount
) VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?);
```

| Rule | Requirement |
| --- | --- |
| `status` is always `NULL` on insert. | FR-014, FR-046 |
| `payment_id` is a newly generated 16-byte UUID. | FR-044 |
| `requested_at` is captured from the application clock. | FR-045 |
| `card_suffix` is derived as the last four characters of the validated PAN. | FR-013 |
| A unique-constraint violation on `idempotency_key` is handled by re-reading the existing row, not by surfacing a database error. | FR-047, FR-054 |
| A failure other than the unique violation is an internal error (500). | FR-036 |

### 2. Find by payment ID

```sql
SELECT payment_id, status, card_suffix, expiry_month, expiry_year,
       currency, amount
FROM payments
WHERE payment_id = ?;
```

Returns zero or one row. The API layer converts the 16-byte key to a UUID string. Used by `GET` and `HEAD /payment/{id}` (FR-016, FR-019, FR-026).

### 3. Find by idempotency key

```sql
SELECT payment_id, request_hash, status, card_suffix, expiry_month,
       expiry_year, currency, amount
FROM payments
WHERE idempotency_key = ?;
```

The caller compares `request_hash` with the newly computed hash. The key column is case-sensitive by SQLite's default `BINARY` collation; the key is not trimmed or normalised (OQ-02).

### 4. Update final status

```sql
UPDATE payments
SET status = ?
WHERE payment_id = ?
  AND status IS NULL;
```

| Rule | Requirement |
| --- | --- |
| Only `Authorized` or `Declined` may be passed. | FR-002, FR-003, FR-046 |
| The guard `status IS NULL` prevents an in-flight or late writer from overwriting a final status. | FR-015, FR-054 |
| Zero updated rows means the payment was already final or does not exist; the caller must not fabricate a success. | FR-015 |
| The bank authorization code is not updated because it is not stored. | FR-051, OQ-15 |

### 5. Optional inspection query

The `idx_payments_requested_at` index supports operator inspection and future archival queries ordered by time. No separate archive table or deletion operation is required.

## Lookup and idempotency rules

| State found by key | Hash comparison | Action | Bank call | HTTP |
| --- | --- | --- | --- | --- |
| No row | — | Insert pending row | Yes, after commit | 201 if final; 502/503 on failure |
| Row with `status` `Authorized` or `Declined` | Equal | Return stored payment; do not modify | No | 200 |
| Row with `status` `NULL` | Equal | Return in-progress conflict; do not modify | No | 409 `PAYMENT_IN_PROGRESS` |
| Any row | Not equal | Return conflict; do not modify | No | 409 `IDEMPOTENCY_KEY_CONFLICT` |

Concurrency rule: the unique constraint on `idempotency_key` is the arbiter. If two requests both see "no row", one insert succeeds and proceeds; the loser re-reads and applies the table above. No duplicate payment row and no second bank call are permitted for the same key/hash (FR-047, FR-054).

## Pending versus final status

| Aspect | Pending | Final |
| --- | --- | --- |
| `status` value | `NULL` | `Authorized` or `Declined` |
| When written | Before the bank call | After the bank reply, before the gateway response |
| Bank call status | In flight, failed, or crash-interrupted | Completed with a valid authorised/declined response |
| Retrieval | Proposed `200` with `status: null` (OQ-11) | `200` with the stored status |
| Idempotent retry | 409 `PAYMENT_IN_PROGRESS` | 200 replay |
| Retention | Retained | Retained |

A pending row is a real payment attempt, not an error row. It exists so the gateway can preserve the attempt for archival and inspection and so a retry can be recognised. `Rejected` is never stored; invalid requests create no row (FR-004).

## Hashing and salting

### Inputs

The request hash is computed from validated values only:

| Component | Canonical representation |
| --- | --- |
| Full card number | Digits exactly as supplied, without separators |
| Expiry | `MM/YYYY`, month zero-padded to two digits, year four digits |
| CVV | Digits exactly as supplied |
| Currency | Uppercase three-character code |
| Amount | Base-10 integer string, no sign or leading zeros beyond the value |

### Construction

Proposed canonical string:

```
<salt>|<card_number>|<MM/YYYY>|<cvv>|<currency>|<amount>
```

Then `SHA-256` and lowercase hexadecimal encoding. The salt is a fixed configured value and is not stored in the database. The field order, delimiter, salt placement, and encoding are proposed because the draft states only that the components are "concatenated"; see OQ-21.

### Stored representation

| Property | Value |
| --- | --- |
| Column | `request_hash TEXT` |
| Length | Exactly 64 characters |
| Alphabet | Lowercase hexadecimal `0-9a-f` |
| Salt storage | Not stored; fixed application configuration |
| Reversibility | One-way; PAN and CVV cannot be recovered |
| Use | Equality comparison during idempotency lookup only |

Changing the salt or canonicalisation invalidates all existing hashes and would make old keys appear to conflict with identical retries. Salt rotation and hash migration are out of scope; the fixed salt is a known limitation of the initial scope (OQ-21). The draft notes that a future version could add a merchant identifier or similar value to the fixed salt to improve salting; merchant identity is out of scope, so the fixed salt is used now.

## Forbidden and permitted data

| Data | Store | Why |
| --- | --- | --- |
| Full PAN | **Forbidden** | Compliance risk; draft requires one-way storage and only allows the last four digits |
| CVV | **Forbidden** | Never stored by a compliant gateway; used only transiently for the bank request and hash |
| Bank authorization code | **Forbidden in this schema** | Not part of the draft's field list or the gateway response; see OQ-15 |
| Raw request body | **Forbidden** | Contains PAN and CVV |
| Response body | **Forbidden** | Not needed for archival; contains only non-sensitive fields, but retaining it duplicates data |
| Salt | **Forbidden in the database** | Would allow offline guessing if the database leaked; keep in configuration |
| Last four card digits | Permitted | Required for response and visual identification |
| Expiry month/year | Permitted | Required by the draft and response contract |
| Currency and amount | Permitted | Required by the response contract |
| Request hash | Permitted | Idempotency comparison |
| Idempotency key | Permitted | Required for replay/conflict detection |
| Payment ID | Permitted | Retrieval key |
| Timestamp | Permitted | Archival and inspection |

The database contents MUST NOT permit reconstruction of the full PAN or CVV. A leaked database reveals the last four digits, expiry, currency, amount, the request hash, and the idempotency key, but not the full card number or CVV.

## Retention and archival intent

- The draft requires storage of ongoing, completed, and rejected payment attempts for archival and inspection. In this specification, "rejected" is interpreted as the 400 validation outcome, which is **not persisted** because `docs/draft/api.md` explicitly says nothing is registered on validation failure. This contradiction is recorded in OQ-28.
- Persisted rows are retained indefinitely for the life of the database. There is no deletion endpoint, TTL, or background purge (FR-048, SHOULD).
- The `requested_at` index supports inspection ordered by time.
- A future archival policy, retention period, or external archive is out of scope and unresolved in OQ-24.
- Crash-interrupted pending rows remain in storage for inspection; reconciliation is out of scope (OQ-26).

## Operational checks

- Verify the schema has no PAN/CVV columns.
- Verify a database dump from a test payment contains the card suffix and request hash but not the submitted PAN or CVV.
- Verify a second insert with the same idempotency key fails at the database level.
- Verify a status update cannot overwrite an already-final row.
- Verify startup twice preserves existing rows.
- Verify the hash is 64 lowercase hex characters and changes when any input component changes.
