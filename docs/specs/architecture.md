# Architecture

This document describes the internal design needed to satisfy [`requirements.md`](requirements.md). It stays within the technologies named by the draft: SQLite with direct SQL, salted SHA-256, and an HTTP JSON gateway. It does not introduce frameworks, queues, caches, or product features that the sources do not call for.

## Design principles

| Principle | Interpretation | Source |
| --- | --- | --- |
| **Clear communication** | Every validation or connection failure returns a plain-English message plus a stable machine-readable error code. | Draft `architecture.md` "Clear communication" |
| **Idempotency** | A retried payment with the same key and details must not charge twice; a reused key with different details must conflict. | Draft `architecture.md` "Idempotency"; Draft `storage.md` |
| **Data security** | Full PAN and CVV are transient request data. Only the last four digits and a salted one-way hash may persist. Nothing sensitive is returned or logged. | Draft `architecture.md` "Data security"; Draft `storage.md` "Hashing" |
| **Synchronous outcome** | The gateway waits for the bank reply before returning a final `Authorized` or `Declined`. | Draft `api.md` "Making Payments" |
| **Simplicity** | Small, explicit components; direct SQL; no ORM; no speculative abstraction. | Draft `storage.md`; Challenge "Implementation considerations" |

## Components and responsibilities

| Component | Responsibility | Requirements |
| --- | --- | --- |
| **HTTP/API layer** | Routes requests, parses JSON, maps methods (`POST`, `GET`, `HEAD`), sets status codes and `Content-Type`, and invokes error handling. | FR-001, FR-016, FR-021 to FR-028 |
| **Request validator** | Validates presence, types, lengths, numeric-only rules, expiry, currency set, amount integrality, and the idempotency key. Aggregates field errors. | FR-004 to FR-011, FR-029, FR-052, FR-057 |
| **Payment orchestrator** | Executes the ordered flow: validate → idempotency lookup → persist pending → call bank → update status → respond. | FR-014, FR-015, FR-032, FR-034, FR-035 |
| **Idempotency resolver** | Computes/looks up the request hash, compares key/hash, decides replay versus conflict, and coordinates the atomic insert. | FR-029 to FR-032, FR-042, FR-047, FR-054 |
| **Request hasher** | Produces the salted SHA-256 digest over the canonical payment components. | FR-042 |
| **Bank client** | Sends the simulator request, enforces a bounded timeout, parses the response, and classifies transport/HTTP/body outcomes. | FR-033 to FR-035, NFR-011 |
| **Payment repository** | Inserts pending rows, finds by ID, finds by idempotency key, and updates final status using direct SQL. | FR-040, FR-043 to FR-047 |
| **Schema initializer** | Creates the SQLite schema idempotently at startup. | FR-055 |
| **Clock/time source** | Supplies the current time for expiry validation and request timestamps; must be controllable in tests. | FR-008, FR-045, NFR-010 |
| **Error handler** | Converts validation, routing, idempotency, bank, and unexpected failures into the error envelope. | FR-036, FR-037, FR-039 |
| **Health handler** | Returns the fixed `{"status":"pass"}` response and supports `HEAD`. | FR-021 to FR-023 |
| **Configuration** | Holds the local port, SQLite file path, supported currency set, hash salt, bank URL, and timeouts. | FR-009, FR-028, FR-042, FR-055, NFR-006 |

## Request flows

### 1. Create a payment — `POST /payment`

```
Client
  │  POST /payment + JSON + Idempotency-Key
  ▼
HTTP/API layer
  │  parse JSON ── malformed ──► 400 INVALID_REQUEST_BODY (no persistence)
  ▼
Request validator
  │  any field invalid ───────► 400 VALIDATION_ERROR (no persistence, no bank)
  ▼
Request hasher
  │  canonicalise card_number|expiry|currency|amount|cvv + salt
  │  SHA-256 → 64 lowercase hex characters
  ▼
Idempotency resolver
  │  find by key
  ├─ key absent ──────────────► persist pending row (atomic insert)
  ├─ key + same hash + final ─► 201 Created, replay stored body (no bank)
  ├─ key + same hash + pending► 409 PAYMENT_IN_PROGRESS (no bank)
  └─ key + different hash ────► 422 IDEMPOTENCY_KEY_CONFLICT (no bank)
  ▼
Persist pending
  │  status = NULL, requested_at, card suffix, expiry, currency, amount, hash
  ▼
Bank client
  │  POST http://localhost:8080/payment
  ├─ 200 authorized: true ────► update status Authorized ──► 201 Created
  ├─ 200 authorized: false ───► update status Declined ────► 201 Created
  ├─ 503 / transport failure ─► leave pending ─────────────► 503 BANK_UNAVAILABLE
  └─ other/unparseable ───────► leave pending ─────────────► 502 BANK_ERROR
```

Ordering invariants:

1. Validation completes before any persistence or idempotency replay. An invalid request with a previously used key still returns 400 and does not replay.
2. Idempotency lookup completes before a new row is inserted and before any bank call.
3. A pending row exists before the bank is called.
4. The final status is persisted before the 201 response is returned.
5. A request that conflicts or replays never calls the bank.
6. No full PAN or CVV is written to the row, logs, or response.

### 2. Retrieve a payment — `GET /payment/{id}`

```
GET /payment/{id}
  │
  ▼
Parse path identifier
  ├─ not a UUID ──────────────► 400 INVALID_PAYMENT_ID
  ▼
Repository lookup by 16-byte UUID
  ├─ not found ───────────────► 404 PAYMENT_NOT_FOUND
  └─ found
       ├─ final status ───────► 200 OK with Authorized/Declined body
       └─ pending status ─────► 409 PAYMENT_IN_PROGRESS (OQ-11)
```

The retrieval response contains only stored fields; it never reconstructs or reveals card data. The card suffix is stored as text, so leading zeros survive.

### 3. `HEAD` flow

`HEAD` runs the same lookup and status determination as `GET`, then omits the response body while retaining status and headers (FR-026). For `/health`, the same fixed status and `Content-Type` are retained with no body.

### 4. Health flow

`GET /health` returns `200` and `{"status":"pass"}` without touching the database or the bank. `HEAD /health` returns the same headers with no body. Other methods return 405 (FR-021 to FR-023).

## Idempotency flow

### Request identity

A payment request is identified by the tuple `(idempotency_key, request_hash)`. The key is supplied by the client and is globally scoped. The hash is computed server-side from the validated payment details.

### Decision table

| Stored key | Stored hash equals new hash | Stored status | Action | HTTP |
| --- | --- | --- | --- | --- |
| Absent | — | — | Insert pending, call bank | 201/502/503 |
| Present | Yes | `Authorized` or `Declined` | Return stored payment; no bank call | 201 |
| Present | Yes | `NULL` (pending) | Return in-progress conflict; no bank call | 409 `PAYMENT_IN_PROGRESS` |
| Present | No | Any | Return conflict; no bank call; do not modify the row | 422 `IDEMPOTENCY_KEY_CONFLICT` |

### Concurrency

The storage layer enforces a unique constraint on the idempotency key (FR-047). Two simultaneous requests with the same key can both observe "absent" before either inserts. The atomic insert resolves the race:

- One insert succeeds and proceeds to the bank.
- The loser re-reads the stored row. If the hash differs, it returns 422 `IDEMPOTENCY_KEY_CONFLICT`. If the hash matches and the row is final, it replays with 201. If the hash matches and the row is still pending, it returns 409 `PAYMENT_IN_PROGRESS`.

The implementation SHOULD keep the database write transaction short and SHOULD NOT hold a transaction open across the bank call. The pending row is committed before the external call, and the final update is a separate write. A crash between the bank call and the status update leaves a pending row; reconciliation of such rows is out of scope and listed in OQ-26.

### Why the hash includes the CVV

The draft explicitly includes the CVV in the hash input. The CVV is used only as transient material for the digest; it is never stored, returned, or logged. Including it makes two requests with different CVVs conflict under the same key, matching the draft's definition of the same request.

## Bank-call flow and failure handling

### Request construction

The bank client builds the simulator request only after the pending row is committed:

| Gateway input | Bank field | Transformation |
| --- | --- | --- |
| `card_number` | `card_number` | Pass the validated PAN unchanged; transient only |
| `expiry_month` + `expiry_year` | `expiry_date` | Format as `MM/YYYY` with a two-digit month |
| `currency` | `currency` | Pass unchanged |
| `amount` | `amount` | Pass the minor-unit integer unchanged |
| `cvv` | `cvv` | Pass unchanged; transient only |

### Response classification

| Bank observation | Classification | Persistence | Gateway response |
| --- | --- | --- | --- |
| HTTP 200, body `authorized: true` | Authorised | Update status `Authorized` | 201 with `Authorized` |
| HTTP 200, body `authorized: false` | Declined | Update status `Declined` | 201 with `Declined` |
| HTTP 503 | Unavailable | Leave pending | 503 `BANK_UNAVAILABLE` |
| Connection refused, DNS failure, timeout | Unavailable | Leave pending | 503 `BANK_UNAVAILABLE` |
| HTTP 400 or any other 4xx | Unexpected | Leave pending | 502 `BANK_ERROR` |
| Any other 5xx | Unexpected | Leave pending | 502 `BANK_ERROR` |
| HTTP 200 with malformed body or missing `authorized` | Unexpected | Leave pending | 502 `BANK_ERROR` |

The exact status mapping is proposed in OQ-12. The gateway MUST NOT convert an unavailable bank into `Declined` and MUST NOT retry automatically (FR-035, FR-056).

### Timeouts and retries

The client SHOULD use finite connect and read timeouts so a hung simulator cannot hang the request indefinitely (NFR-011). No automatic retry is performed because a blind retry can duplicate a charge. The pending row and the original idempotency key preserve the attempt for inspection.

## Validation flow

Validation runs in this order, but all detectable field errors are aggregated into one 400 response (FR-057):

1. **Body parse** — malformed JSON or an unmappable type returns `INVALID_REQUEST_BODY`.
2. **Required fields** — missing card number, expiry month, expiry year, currency, amount, CVV, or idempotency key.
3. **Card number** — string, 14-19 characters, digits only.
4. **Expiry month** — integer, 1-12.
5. **Expiry year/month** — four-digit year; combination not earlier than the current year/month; current month accepted per OQ-07.
6. **Currency** — exactly three characters and in the configured set of no more than three codes; proposed `GBP`, `USD`, `EUR`, uppercase.
7. **Amount** — integer, no fractional component; minor units; zero/negative accepted under the proposed no-extra-rule default (OQ-09).
8. **CVV** — string, 3-4 characters, digits only.
9. **Idempotency key** — 1-64 characters.

Validation errors MUST identify the field and the rule, but MUST NOT include the submitted value. The validator never writes to storage and never calls the bank.

## Error-reporting model

```
Failure source                Envelope error             Status
───────────────────────────────────────────────────────────────
Malformed body                INVALID_REQUEST_BODY       400
Field rule violation          VALIDATION_ERROR           400
Malformed UUID                INVALID_PAYMENT_ID         400
Missing/invalid key           INVALID_IDEMPOTENCY_KEY    400
Key/hash mismatch             IDEMPOTENCY_KEY_CONFLICT   422
Pending replay or retrieval   PAYMENT_IN_PROGRESS        409
Unknown UUID                  PAYMENT_NOT_FOUND          404
Unknown route                 NOT_FOUND                  404
Unsupported method            METHOD_NOT_ALLOWED         405
Bank unavailable              BANK_UNAVAILABLE           503
Unexpected bank response      BANK_ERROR                 502
Unhandled gateway failure     INTERNAL_ERROR             500
```

Rules:

- The `message` is plain English and safe to show to a merchant.
- The `error` field is stable and safe for automation.
- `details[]` is used for validation and names fields/rules only.
- No error path may include a PAN, CVV, SQL statement, stack trace, salt, or hash input in the response.
- A 404 for an unknown route is distinct from a 404 for an unknown payment by its code, even though both use HTTP 404.

## Card-data protection and hashing

### Data classification

| Data | Allowed in memory | Allowed in response | Allowed in storage | Allowed in logs |
| --- | --- | --- | --- | --- |
| Full PAN | Yes, transient | No | No | No |
| Last four digits | Yes | Yes | Yes | MAY, if needed for support |
| CVV | Yes, transient | No | No | No |
| Expiry month/year | Yes | Yes | Yes (required by draft) | MAY |
| Currency, amount | Yes | Yes | Yes | MAY |
| Request hash | Yes | No | Yes | MAY |
| Idempotency key | Yes | No (not echoed) | Yes | MAY |
| Payment ID | Yes | Yes | Yes | MAY |
| Bank authorization code | Yes, transient | No | No | No |

### Hash construction

The draft requires a salted SHA-256 hash over:

1. Full card number
2. Expiry
3. CVV
4. Currency and amount

The proposed canonical form is:

```
salt || card_number || "|" || expiry_month(2 digits) || "/" || expiry_year(4 digits)
     || "|" || cvv || "|" || currency || "|" || amount(decimal integer)
```

Then compute SHA-256 and encode as 64 lowercase hexadecimal characters. The salt is a fixed configured string, not stored in the database. The exact delimiter, field order, encoding, and salt value are proposals because the draft only says "concatenated"; see OQ-21.

Properties required of the construction:

- Deterministic for identical validated inputs.
- Sensitive to any change in card number, expiry, CVV, currency, or amount.
- One-way: the PAN and CVV cannot be recovered from the hash.
- Independent of JSON formatting, whitespace, and object member order.
- Never logged together with its plaintext input.

### Logging and serialization rules

- Request/response models MUST NOT expose the PAN or CVV through `toString()`, debug rendering, or structured logging. The skeleton's request `toString()` currently includes the CVV; it must be corrected. See OQ-33.
- Access logs MUST NOT include request bodies for `POST /payment`.
- Exception messages MUST NOT concatenate request fields.
- Error `details` MUST NOT echo submitted values.
- The accepted card suffix, payment ID, status, and hash MAY be logged for diagnostics.

### Storage boundary

Only the fields listed in [`storage.md`](storage.md) may be persisted. The full PAN and CVV are passed to the bank client and then become unreachable to the application. The request hash is the only derived representation of the full card data that survives the request.

## State model

```
                 validation passes
(no row) ──────────────────────────────► pending (status NULL)
                                              │
                       bank 200 authorized ───┼──► Authorized (final)
                       bank 200 declined ─────┼──► Declined (final)
                       bank failure ──────────┴──► pending (stays NULL)

validation fails ──► no row (Rejected outcome, HTTP 400)
idempotent replay ─► existing row unchanged
conflict ──────────► existing row unchanged
```

`Rejected` is not a persisted state. It is the challenge-level outcome for invalid input, represented by the 400 validation response (FR-004, FR-046).

## Explicit out-of-scope items

- Merchant authentication and per-merchant idempotency scoping.
- CORS and `OPTIONS` preflight.
- Asynchronous processing, queues, webhooks, and callbacks.
- Automatic retry, circuit breaking, or bank reconciliation.
- Refunds, voids, captures, partial amounts, and recurring payments.
- Multi-merchant data isolation.
- Real card-network connectivity or PCI certification.
- Currency exponents other than two decimal places.
- Retention/deletion jobs and reporting.
- Distributed locking, caching, and horizontal scaling.
- A database server, ORM, migration framework, or schema versioning tool.
