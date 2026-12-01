# Testing Specification

This document defines the test strategy and the requirement-to-test matrix. A requirement is not considered complete until the mapped tests exist and pass. Test identifiers (`T-###`) are stable references for implementation planning; they do not prescribe a framework.

* When asserting responses, verify not just that the numeric properties exist and match expected format, but that they match the input parameters in the request

## Strategy

| Level | Purpose | Scope | Dependencies |
| --- | --- | --- | --- |
| **Unit** | Fast, isolated verification of rules and transformations | Validators, hash construction, idempotency decision table, bank response classification, UUID/byte conversion, repository SQL behaviour | In-memory or temporary SQLite; controllable clock; mocked bank client |
| **End-to-end API** | Verify the HTTP contract and orchestration through the real application stack | `POST /payment`, `GET`/`HEAD /payment/{id}`, `/health`, routing, error envelopes, persistence, idempotency | Running application or in-process test harness, in-process test client or HTTP client, isolated SQLite, stubbed bank client |

### Test-data rule

Tests MUST NOT commit literal full card numbers or CVVs (NFR-007, NFR-011). Construct test PANs and CVVs at runtime from a generated prefix/body plus the required final digit, and generate or configure the CVV. This keeps the repository free of card-like secrets and still exercises the simulator's suffix rule. Assertions may check the generated suffix and must never print the full PAN or CVV on failure.

### Isolation and determinism

- Each test uses an isolated SQLite database (temporary file or in-memory) or rolls back its rows.
- Expiry tests use a fixed/controllable clock, not the wall clock (NFR-010).
- Bank tests use a stub whose call count is asserted; no test depends on the real network unless explicitly tagged as a bank-contract test.
- Tests assert stable error codes, not only prose (FR-037).
- Repeated runs must produce the same result.

## End-to-end API coverage

### Payment lifecycle

| Scenario | Expected |
| --- | --- |
| Valid body, odd-ending simulated card, new key | 201 `Authorized`; response has exactly the seven business fields; only suffix card data; bank called once; row final |
| Valid body, non-zero even-ending simulated card, new key | 201 `Declined`; row final; bank called once |
| Valid body, zero-ending simulated card, new key | 503 `BANK_UNAVAILABLE`; row pending; no fabricated status |
| Inspect T-001/T-002 responses | No `card_number`, `cvv`, `authorization_code`, or full PAN; `last_four_card_digits` is the four-digit string |
| Inspect status strings from T-001/T-002 and the database | Exactly `Authorized` or `Declined`; no `REJECTED`, lowercase, or whitespace variants |
| Amount `1` and `1050` | Bank and response receive the same minor-unit integer; no scaling |

### Idempotency

| Scenario | Expected |
| --- | --- |
| Valid body, odd-ending card number, second request with same key | 201 `Authorized`, second response fully matches first one, no extra call to bank |
| Valid body, non-zero even-ending card number, second request with same key | 201 `Declined`, second response fully matches first one, no extra call to bank |
| Valid body, two different odd-ending card numbers, both using same key | 422 error on second response, only one bank call |
| Valid body, two different non-zero even-ending card numbers, both using same key | 422 error on second response, only one bank call |
| Valid body, same payment request twice, with two different keys | 201 responses both, two bank calls made |

### Retrieval

| Request | Expected |
| --- | --- |
| `GET /payment/{id}` for an authorized and a declined payment | 200; same fields/status as creation; no card data beyond suffix |
| `GET /payment/{random valid UUID}` | 404 `PAYMENT_NOT_FOUND` |
| `/payment/not-a-uuid`, `/payment/123`, malformed hyphenation | 400 `INVALID_PAYMENT_ID` |
| Retrieval of a pending payment | 409 `PAYMENT_IN_PROGRESS`; no payment body |

### `HEAD`

| Request | Expected |
| --- | --- |
| `HEAD /payment/{id}` existing | 200; empty body; same `Content-Type`/length headers as `GET` |
| `HEAD /payment/{id}` malformed and unknown | 400 and 404 respectively; empty body |
| `HEAD /health` | 200; empty body; JSON content type |
| `HEAD /payment` | 405, because there is no GET collection resource (OQ-19) |

### Health

| Request | Expected |
| --- | --- |
| `GET /health` | 200; `{"status":"pass"}` and no other required fields |
| `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS` on `/health` | 405 `METHOD_NOT_ALLOWED`; `Allow` header SHOULD list `GET, HEAD` |

### Routing and methods

| Request | Expected |
| --- | --- |
| `GET /unknown`, `POST /unknown`, `GET /payment/{id}`, nested paths | 404 `NOT_FOUND` |
| `PUT`/`DELETE` on `/payment`; `POST`/`PUT`/`PATCH`/`DELETE` on `/payment/{id}`; `PUT`/`PATCH`/`DELETE` on `/health` | 405 `METHOD_NOT_ALLOWED`; `Allow` header |
| `OPTIONS` on known and unknown routes | 405 on known routes, 404 on unknown; no CORS headers (OQ-20) |
| Valid payment and retrieval with no credentials | Success; no auth challenge |
| Successful and error responses | `Content-Type: application/json`; bodies are valid JSON |

### Error handling

| Scenario | Expected |
| --- | --- |
| 400 validation, 400 malformed body, 400 bad UUID, 400 bad key, 404 payment, 404 route, 405 method, 422 conflict, 409 in-progress, 502 bank error, 503 bank unavailable | Each has the correct `error`, HTTP status, and a plain-English `message`; `details` present for field validation |
| Every error response from negative tests | No full PAN, CVV, SQL, stack trace, salt, or hash input appears; field-level messages name rules, not values |
