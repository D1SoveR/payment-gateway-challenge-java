# Testing Specification

This document defines the test strategy and the requirement-to-test matrix. A requirement is not considered complete until the mapped tests exist and pass. Test identifiers (`T-###`) are stable references for implementation planning; they do not prescribe a framework.

## Strategy

| Level | Purpose | Scope | Dependencies |
| --- | --- | --- | --- |
| **Unit** | Fast, isolated verification of rules and transformations | Validators, hash construction, idempotency decision table, bank response classification, UUID/byte conversion, repository SQL behaviour | In-memory or temporary SQLite; controllable clock; mocked bank client |
| **End-to-end API** | Verify the HTTP contract and orchestration through the real application stack | `POST /payment`, `GET`/`HEAD /payment/{id}`, `/health`, routing, error envelopes, persistence, idempotency | Running application or in-process test harness, in-process test client or HTTP client, isolated SQLite, stubbed bank client |
| **Bank contract** | Verify the gateway against the supplied simulator | Request shape, odd/even/zero card outcomes, 400/503 responses | Running Mountebank simulator on port 8080 |
| **Static/security checks** | Verify absence of forbidden data | Schema inspection, database dump scan, captured-log scan, response scan | Test fixtures and logs |
| **Build/local checks** | Verify the submission compiles and runs | Gradle build, application startup, simulator startup, manual flow | JDK 17, Docker or Podman |

### Test-data rule

Tests MUST NOT commit literal full card numbers or CVVs (NFR-007, NFR-011). Construct test PANs and CVVs at runtime from a generated prefix/body plus the required final digit, and generate or configure the CVV. This keeps the repository free of card-like secrets and still exercises the simulator's suffix rule. Assertions may check the generated suffix and must never print the full PAN or CVV on failure.

### Isolation and determinism

- Each test uses an isolated SQLite database (temporary file or in-memory) or rolls back its rows.
- Expiry tests use a fixed/controllable clock, not the wall clock (NFR-010).
- Bank tests use a stub whose call count is asserted; no test depends on the real network unless explicitly tagged as a bank-contract test.
- Tests assert stable error codes, not only prose (FR-037).
- Repeated runs must produce the same result.

## Unit-test coverage

### Validation

| Test | Inputs | Expected |
| --- | --- | --- |
| T-006 | Each of the six payment fields omitted in turn; idempotency key omitted | 400 `VALIDATION_ERROR` or `INVALID_IDEMPOTENCY_KEY`; no row; no bank call |
| T-007 | Card number lengths 13, 14, 19, 20; letters; spaces; hyphens; plus sign; Unicode digits | 14 and 19 numeric pass; all others fail with a field-level message that does not echo the value |
| T-008 | Expiry months 0, 1, 12, 13, -1, 4.5, `"04"` | 1 and 12 pass; 0, 13, negative, fraction, and string fail |
| T-009 | Expiry year/month before, equal to, and after the fixed current month | Past fails; current month passes (proposal OQ-07); future passes; four-digit rule per OQ-08 |
| T-010 | Currencies `GBP`, `USD`, `EUR`, `gbp`, `US`, `USDD`, `JPY` | Only the three proposed uppercase codes pass; others fail |
| T-011 | Amounts `1`, `1050`, `10.5`, `"100"`, `0`, `-1` | Integers pass (including zero/negative under the proposed OQ-09 default); fractional/string fail |
| T-012 | CVVs: 3-digit numeric, 4-digit numeric, 2-digit, 5-digit, non-numeric, leading-zero 3-digit | 3-4 numeric strings pass; 2/5/non-numeric fail; leading zero preserved |
| T-013 | Request with multiple invalid fields | One 400 response lists all invalid fields (FR-057) |
| T-014 | Malformed JSON, JSON array, wrong scalar types | 400 `INVALID_REQUEST_BODY`; no row; no bank call |

Assertions for T-006 to T-014: no database row is created, no bank client call is recorded, the response is JSON, and the response body contains no submitted PAN or CVV.

### Hashing

| Test | Inputs | Expected |
| --- | --- | --- |
| T-018 | Same canonical input twice; change card number; change expiry; change CVV; change currency; change amount | Deterministic equal hashes for identical input; different hash for every component change; 64 lowercase hex characters; no reversible PAN/CVV in the hash output |

Also assert that JSON member order, whitespace, and unrelated formatting do not affect the hash.

### Idempotency decision

| Test | Scenario | Expected |
| --- | --- | --- |
| T-019 | Existing final row, same key, same hash | 200 replay; stored body returned; zero additional bank calls |
| T-020 | Existing row, same key, different hash (amount/card/expiry/CVV/currency each varied) | 409 `IDEMPOTENCY_KEY_CONFLICT`; row unchanged; zero bank calls |
| T-021 | Missing, empty, and 33-character key | 400; no row; no bank call |
| T-022 | 1-character and 32-character keys | Accepted; row created |
| T-023 | Existing pending row, same key, same hash | 409 `PAYMENT_IN_PROGRESS`; no bank call |
| T-024 | Two concurrent identical requests | One row; at most one bank call; the other replays or returns in-progress |
| T-025 | Direct repository insert with a duplicate key | Unique constraint rejects; no second row |

### Bank response classification

| Test | Bank observation | Expected |
| --- | --- | --- |
| T-001 | 200 `authorized: true` | `Authorized`; row final; bank called once |
| T-002 | 200 `authorized: false` | `Declined`; row final; bank called once |
| T-003 | 503 | Pending; `BANK_UNAVAILABLE`; bank called once |
| T-004 | Connection refused / timeout | Pending; `BANK_UNAVAILABLE`; no retry |
| T-005 | 200 malformed body, missing `authorized`, unexpected 4xx/5xx | Pending; `BANK_ERROR` |

### Repository and UUID

| Test | Expected |
| --- | --- |
| T-016 | Schema has no PAN/CVV/authorization-code column; inserted row has suffix, hash, expiry, currency, amount, timestamp, null status |
| T-043 | Startup DDL twice succeeds; existing rows preserved; no manual schema step |
| T-044 | `requested_at` is present and stable across the status update |
| T-045 | Payment ID is a UUID string in the API and 16 bytes in storage; two payments differ |
| T-047 | No deletion route; an old row remains retrievable |
| T-050 | Authorization code is neither returned nor stored |

## End-to-end API coverage

### Payment lifecycle

| Test | Scenario | Expected |
| --- | --- | --- |
| T-001 | Valid body, odd-ending simulated card, new key | 201 `Authorized`; response has exactly the seven business fields; only suffix card data; bank called once; row final |
| T-002 | Valid body, non-zero even-ending simulated card, new key | 201 `Declined`; row final; bank called once |
| T-003 | Valid body, zero-ending simulated card, new key | 503 `BANK_UNAVAILABLE`; row pending; no fabricated status |
| T-015 | Inspect T-001/T-002 responses | No `card_number`, `cvv`, `authorization_code`, or full PAN; `card_number_last_four` is the four-digit string |
| T-046 | Inspect status strings from T-001/T-002 and the database | Exactly `Authorized` or `Declined`; no `REJECTED`, lowercase, or whitespace variants |
| T-049 | Amount `1` and `1050` | Bank and response receive the same minor-unit integer; no scaling |

### Retrieval

| Test | Request | Expected |
| --- | --- | --- |
| T-026 | `GET /payment/{id}` for an authorized and a declined payment | 200; same fields/status as creation; no card data beyond suffix |
| T-027 | `GET /payment/{random valid UUID}` | 404 `PAYMENT_NOT_FOUND` |
| T-028 | `/payment/not-a-uuid`, `/payment/123`, malformed hyphenation | 400 `INVALID_PAYMENT_ID` |
| T-029 | Retrieval of a pending payment | 200 with `status: null` (proposal OQ-11); test must be updated if OQ-11 changes |

### `HEAD`

| Test | Request | Expected |
| --- | --- | --- |
| T-030 | `HEAD /payment/{id}` existing | 200; empty body; same `Content-Type`/length headers as `GET` |
| T-031 | `HEAD /payment/{id}` malformed and unknown | 400 and 404 respectively; empty body |
| T-032 | `HEAD /health` | 200; empty body; JSON content type |
| T-037 | `HEAD /payment` | 405, because there is no GET collection resource (OQ-19) |

### Health

| Test | Request | Expected |
| --- | --- | --- |
| T-033 | `GET /health` | 200; `{"status":"pass"}` and no other required fields |
| T-034 | `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS` on `/health` | 405 `METHOD_NOT_ALLOWED`; `Allow` header SHOULD list `GET, HEAD` |

### Routing and methods

| Test | Request | Expected |
| --- | --- | --- |
| T-035 | `GET /unknown`, `POST /unknown`, `GET /payment/{id}`, nested paths | 404 `ROUTE_NOT_FOUND` |
| T-036 | `PUT`/`DELETE` on `/payment`; `POST`/`PUT`/`PATCH`/`DELETE` on `/payment/{id}`; `PUT`/`PATCH`/`DELETE` on `/health` | 405 `METHOD_NOT_ALLOWED`; `Allow` header |
| T-038 | `OPTIONS` on known and unknown routes | 405 on known routes, 404 on unknown; no CORS headers (OQ-20) |
| T-039 | Valid payment and retrieval with no credentials | Success; no auth challenge |
| T-040 | Successful and error responses | `Content-Type: application/json`; bodies are valid JSON |

### Error envelope

| Test | Scenario | Expected |
| --- | --- | --- |
| T-041 | 400 validation, 400 malformed body, 400 bad UUID, 400 bad key, 404 payment, 404 route, 405 method, 409 conflict, 409 in-progress, 502 bank error, 503 bank unavailable | Each has the correct `error_code`, HTTP status, and a plain-English `message`; `details` present for field validation |
| T-042 | Every error response from negative tests | No full PAN, CVV, SQL, stack trace, salt, or hash input appears; field-level messages name rules, not values |

### Persistence and security

| Test | Method | Expected |
| --- | --- | --- |
| T-016 | Dump the test database after a payment | No submitted PAN or CVV anywhere; suffix and 64-hex hash present; no authorization code |
| T-017 | Capture application logs during valid and invalid payments | No PAN or CVV at any level; request hash, ID, and suffix may appear |
| T-048 | Bank failure scenario, count outbound calls | Exactly one bank call; no automatic retry (FR-056) |
| T-054 | Simulate a hanging bank with a short test timeout | Request returns the bank-failure response within the configured bound; no hang |

## Bank simulator contract tests

These tests require the simulator. Start it with the repository's compose command:

```text
podman compose up -d
# fallback when podman is unavailable:
docker compose up -d
```

The simulator listens on `http://localhost:8080` and supports only `POST /payment`. Tear down with `podman compose down` or `docker compose down`.

| Test | Card ending | Expected simulator response | Expected gateway result |
| --- | --- | --- | --- |
| T-001B | 1, 3, 5, 7, or 9 | 200, `authorized: true`, non-empty `authorization_code` | 201 `Authorized`; authorization code not exposed/stored |
| T-002B | 2, 4, 6, or 8 | 200, `authorized: false`, empty `authorization_code` | 201 `Declined` |
| T-003B | 0 | 503, empty body | 503 `BANK_UNAVAILABLE`; row pending |
| T-006B | Any required simulator field omitted (direct simulator call) | 400 with `error_message` | Not reachable through the gateway after validation; documents the contract |
| T-005B | Simulator returns malformed/unexpected body (stubbed, not the real simulator) | Any | 502 `BANK_ERROR`; row pending |

Additional assertions:

- The bank request body contains exactly `card_number`, `expiry_date`, `currency`, `amount`, and `cvv` with the expected values and `MM/YYYY` expiry.
- The gateway does not implement odd/even/zero logic itself; changing the simulator response changes the gateway outcome.
- A real simulator run does not log the full PAN or CVV.

## Requirement-to-test matrix

| Requirement | Tests |
| --- | --- |
| FR-001 | T-001, T-002, T-006, T-039 |
| FR-002 | T-001, T-001B |
| FR-003 | T-002, T-002B |
| FR-004 | T-006 to T-014, T-041, T-042 |
| FR-005 | T-006 |
| FR-006 | T-007 |
| FR-007 | T-008 |
| FR-008 | T-009 |
| FR-009 | T-010 |
| FR-010 | T-011 |
| FR-011 | T-012 |
| FR-012 | T-001, T-002, T-015 |
| FR-013 | T-015, T-016, T-042 |
| FR-014 | T-001, T-016 |
| FR-015 | T-001, T-002, T-026 |
| FR-016 | T-026 |
| FR-017 | T-026, T-045 |
| FR-018 | T-028 |
| FR-019 | T-027 |
| FR-020 | T-026 |
| FR-021 | T-033 |
| FR-022 | T-032 |
| FR-023 | T-034 |
| FR-024 | T-035 |
| FR-025 | T-034, T-036 |
| FR-026 | T-030, T-031, T-032, T-037 |
| FR-027 | T-040 |
| FR-028 | T-052 |
| FR-029 | T-021, T-022 |
| FR-030 | T-019, T-023 |
| FR-031 | T-020 |
| FR-032 | T-006, T-019, T-020 |
| FR-033 | T-001B, T-049 |
| FR-034 | T-001, T-002, T-003, T-001B, T-002B |
| FR-035 | T-003, T-004, T-005, T-003B, T-005B |
| FR-036 | T-041, T-042 |
| FR-037 | T-041 |
| FR-038 | T-039 |
| FR-039 | T-015, T-042 |
| FR-040 | T-016 |
| FR-041 | T-017, T-042 |
| FR-042 | T-018 |
| FR-043 | T-016, T-043 |
| FR-044 | T-045 |
| FR-045 | T-044 |
| FR-046 | T-001, T-003, T-023 |
| FR-047 | T-025 |
| FR-048 | T-047 |
| FR-049 | T-049 |
| FR-050 | T-046 |
| FR-051 | T-050 |
| FR-052 | T-014 |
| FR-053 | T-024, T-039 |
| FR-054 | T-024 |
| FR-055 | T-043 |
| FR-056 | T-048 |
| FR-057 | T-013 |
| NFR-001 | T-051 |
| NFR-002 | This matrix and the full suite |
| NFR-003 | Review checklist T-055 |
| NFR-004 | Review checklist T-055 |
| NFR-005 | Document review: `docs/specs/` and submission note |
| NFR-006 | T-052, T-001B to T-003B |
| NFR-007 | T-016, T-017, T-042 |
| NFR-008 | T-016, T-043 |
| NFR-009 | Code review: direct SQL, no ORM |
| NFR-010 | T-009, T-051; repeated-suite check |
| NFR-011 | T-004, T-054, T-017 |

## Compile and local-operation checks

| Test | Check | Expected |
| --- | --- | --- |
| T-051 | `./gradlew assemble` and `./gradlew test` | Build compiles; all tests pass on JDK 17 |
| T-052 | Start simulator, start gateway on port 8090, call `/health`, create a payment, retrieve it | Local end-to-end flow succeeds |
| T-053 | Run the test suite repeatedly and in a different order | Same results; no shared state or clock dependence |
| T-055 | Review the component list against `architecture.md` and `requirements.md` | No requirement is orphaned; no extra product feature is present; no speculative abstraction |

Manual local flow outline:

1. Start the simulator (`podman compose up -d` or `docker compose up -d`).
2. Build (`./gradlew assemble`) and start the gateway using the repository's run task.
3. `GET http://localhost:8090/health` → `200 {"status":"pass"}`.
4. `POST http://localhost:8090/payment` with a runtime-generated test PAN ending in an odd digit and a generated CVV, plus a fresh `Idempotency-Key` → `201 Authorized`.
5. Repeat the identical request → `200` with the same `id`, no second bank call.
6. Change the amount but keep the key → `409 IDEMPOTENCY_KEY_CONFLICT`.
7. `GET http://localhost:8090/payment/{id}` → `200` with the stored details.
8. Repeat with an even final digit → `Declined`; repeat with zero → `503 BANK_UNAVAILABLE`.
9. Inspect the database and logs: no full PAN or CVV.

## Negative-case checklist

- Missing card number, expiry month, expiry year, currency, amount, CVV, and idempotency key.
- Card number shorter than 14 or longer than 19; non-numeric characters; leading/trailing spaces.
- Expiry month 0, 13, negative, fractional, non-numeric.
- Expired month/year, current month, future month.
- Currency wrong length, unsupported code, lowercase code.
- Amount fractional, string, zero, negative.
- CVV too short, too long, non-numeric.
- Malformed JSON, array body, wrong scalar types.
- Missing, empty, 33-character idempotency key.
- Same key with different amount, card, expiry, CVV, or currency.
- Same key and hash while the original is pending.
- Unknown payment UUID; malformed payment UUID.
- Unknown route; unsupported method; `OPTIONS`; `HEAD /payment`.
- Bank 200 authorised, bank 200 declined, bank 503, bank malformed response, bank timeout.
- Pending payment retrieval.
- Error and log scans for PAN/CVV leakage.
