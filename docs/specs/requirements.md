# Requirements

This document is normative. Each requirement has a stable identifier, an RFC 2119 level, a source reference, and observable acceptance criteria. Requirements that still depend on an unresolved choice reference an item in [`open-questions.md`](open-questions.md).

Source abbreviations:

- `CHALLENGE` — the Checkout.com engineering assessment page fetched from `https://raw.githubusercontent.com/cko-recruitment/.github/main/profile/README.md`.
- `DRAFT api.md` — `docs/draft/api.md`.
- `DRAFT architecture.md` — `docs/draft/architecture.md`.
- `DRAFT storage.md` — `docs/draft/storage.md`.
- `CONTEXT` — repository files read for orientation only (`../../AGENTS.md`, `README.md`, `application.properties`, `docker-compose.yml`, `imposters/bank_simulator.ejs`).

## Actors

| Actor | Responsibility | Source |
| --- | --- | --- |
| **Shopper** | The individual buying goods or services and supplying card details to the merchant. The shopper does not call the gateway directly in this project. | Challenge "Building a payment gateway" |
| **Merchant** | The API client. The merchant submits payment requests, retries safely, retrieves payment details, and uses the health endpoint. | Challenge "Requirements"; Draft `api.md` |
| **Payment gateway** | Validates requests, protects card data, stores payment attempts, calls the acquiring bank, and returns payment outcomes. | Challenge "Building a payment gateway"; Draft `architecture.md` |
| **Acquiring bank / bank simulator** | Authorises or declines the payment and returns an authorization code. Represented by the supplied Mountebank simulator. | Challenge "Bank simulator" |
| **Developer / operator** | Builds, tests, starts the gateway and simulator, and reviews the specification. | Context `../../AGENTS.md`, `README.md` |

## User stories

| ID | Story | Requirements |
| --- | --- | --- |
| US-01 | As a merchant, I can submit a card payment and receive an `Authorized` or `Declined` result so that I know whether the shopper's payment succeeded. | FR-001 to FR-003, FR-012, FR-033, FR-034 |
| US-02 | As a merchant, I receive a clear rejection when my payment request is invalid, and the gateway does not call the bank or create a payment. | FR-004 to FR-011, FR-036, FR-037 |
| US-03 | As a merchant, I can safely retry a payment with the same idempotency key without being charged twice. | FR-029 to FR-032, FR-047, FR-053, FR-054 |
| US-04 | As a merchant, I can retrieve a previously made payment by its identifier for reconciliation and reporting. | FR-016 to FR-020 |
| US-05 | As a merchant, I receive a conflict when I reuse an idempotency key for different payment details. | FR-031 |
| US-06 | As an operator, I can check that the gateway is alive through a health endpoint. | FR-021 to FR-023 |
| US-07 | As an API consumer, I get consistent HTTP behaviour for unknown routes, unsupported methods, and `HEAD` requests. | FR-024 to FR-028 |
| US-08 | As a security reviewer, I can confirm that full card numbers and CVVs never appear in responses, storage, or logs. | FR-013, FR-039 to FR-042, NFR-007, NFR-011 |
| US-09 | As a developer, I can build the project and run it locally against the bank simulator with automated tests. | NFR-001, NFR-002, NFR-006, NFR-010 |
| US-10 | As an integrator, I can rely on published OpenAPI documentation of the service. | NFR-012 |

## Functional requirements

### Payment creation and lifecycle

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-001 | MUST | The gateway MUST expose `POST /payment` to create a card payment for a merchant. | Draft `api.md` "Making Payments"; Challenge "Processing a payment" | A valid JSON request to `POST /payment` is accepted, produces exactly one payment resource, and returns HTTP 201 when it reaches a final status. No other route creates payments. |
| FR-002 | MUST | When the acquiring bank returns an authorised response, the gateway MUST return payment status `Authorized`. | Challenge "Requirements", "Processing a payment" | Given a bank response with HTTP 200 and `authorized: true`, the gateway response contains `"status": "Authorized"` and the persisted status is `Authorized`. |
| FR-003 | MUST | When the acquiring bank returns a non-authorised response, the gateway MUST return payment status `Declined`. | Challenge "Requirements", "Processing a payment" | Given a bank response with HTTP 200 and `authorized: false`, the gateway response contains `"status": "Declined"` and the persisted status is `Declined`. |
| FR-004 | MUST | When validation fails, the gateway MUST reject the request with HTTP 400 and MUST NOT persist a payment and MUST NOT call the bank. | Draft `api.md` "Making Payments"; Challenge "Rejected" outcome | An invalid request returns 400 with an error envelope; the repository has no new row; no bank request is made. This is the project representation of the challenge's `Rejected` outcome. |
| FR-014 | MUST | After validation and idempotency checks pass, the gateway MUST persist the payment as pending before calling the bank. | Draft `api.md` "Making Payments"; Draft `storage.md` "Contents" | The bank call can only be observed after a row exists for the payment with a null status. |
| FR-015 | MUST | After the bank replies, the gateway MUST update the persisted status to `Authorized` or `Declined` before returning the final response. | Draft `api.md` "Making Payments"; Draft `storage.md` "Contents" | A successful create leaves a row whose status matches the returned status; a later retrieval returns the same status. |
| FR-046 | MUST | A payment's persisted status MUST be null while pending and MUST be exactly `Authorized` or `Declined` once final. | Draft `storage.md` "Contents"; Draft `api.md` "Making Payments" | The database contains no other status values; validation rejections are not persisted as `Rejected`. |
| FR-048 | SHOULD | The gateway SHOULD retain all persisted payments for archival and inspection for the life of the database; no deletion endpoint is required. | Draft `storage.md` introduction | No API deletes a payment; retrieving an old payment continues to succeed. Retention duration is unresolved (OQ-24). |

### Payment request validation

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-005 | MUST | A payment request MUST contain a card number, expiry month, expiry year, currency, amount, and CVV. | Challenge "Processing a payment" table | Omitting any one required field returns 400, identifies the missing field, persists nothing, and makes no bank call. |
| FR-006 | MUST | The card number MUST be a string of 14 to 19 characters and MUST contain numeric characters only. | Challenge "Processing a payment" table | 13- and 20-character values return 400; any alphabetic, whitespace, punctuation, or sign character returns 400; 14- and 19-digit values pass this rule. |
| FR-007 | MUST | The expiry month MUST be an integer from 1 to 12 inclusive. | Challenge "Processing a payment" table | 0, 13, negative, fractional, and non-numeric values return 400; 1 and 12 pass. |
| FR-008 | MUST | The expiry year MUST be a four-digit calendar year, and the expiry year and month combination MUST not be earlier than the current year and month. The current month is accepted through its end; if the card is invalidated before month end, the bank declines the transaction. | Challenge "Processing a payment" table | A past month returns 400; a two-digit year returns 400; the current month is accepted; a future month passes. |
| FR-009 | MUST | The currency MUST be a three-character code from the supported set `GBP`, `USD`, `EUR`, matched case-insensitively and canonicalised to uppercase for storage, hashing, the bank request, and the response. | Challenge "Processing a payment" table | A four-character code, a two-character code, an unsupported three-character code, and an unsupported value return 400; `GBP`, `gbp`, `Gbp`, `USD`, and `EUR` pass; the response and stored value are uppercase. |
| FR-010 | MUST | The amount MUST be an integer representing the minor currency unit, with no fractional component, greater than zero, and no greater than 100,000,000 inclusive. | Challenge "Processing a payment" table, amount notes | `1`, `1050`, and `100000000` pass; `0`, negative values, `100000001`, `10.50`, and `"10.50"` return 400. |
| FR-011 | MUST | The CVV MUST be a string of 3 or 4 characters and MUST contain numeric characters only. | Challenge "Processing a payment" table | 2- and 5-character values return 400; non-numeric values return 400; 3- and 4-digit numeric values pass; the CVV is never echoed in the error response. |
| FR-049 | MUST | Amounts MUST be treated as minor units; for the supported currencies the project assumes exactly two decimal places. | Challenge amount notes; Draft `storage.md` "Contents" | The gateway neither multiplies nor divides amounts; the amount is sent to the bank and returned unchanged. |
| FR-052 | MUST | A request body that is not parseable as JSON, or that cannot be mapped to the expected field types, MUST return HTTP 400 with the validation error envelope. | Draft `api.md` "Making Payments"; proposal OQ-29 | Malformed JSON, a JSON array, and a string where an integer is required return 400 and persist nothing. |
| FR-057 | MUST | Validation MUST evaluate all supplied fields and SHOULD report every detectable validation failure in one response rather than stopping at the first. | Draft `architecture.md` "Clear communication" | A request with two invalid fields returns a 400 whose `details` contains both fields. |

### Payment response data

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-012 | MUST | A payment that reached the bank MUST return `id`, `status`, `last_four_card_digits`, `expiry_month`, `expiry_year`, `currency`, and `amount`. | Challenge "Processing a payment" response table | The response body contains exactly the specified business fields; `status` is `Authorized` or `Declined`; card data is limited to the four-digit string. |
| FR-013 | MUST | Card data in any gateway response MUST be limited to the last four digits; full card numbers and CVVs MUST NOT appear. | Challenge response table, "Card number" note; Draft `architecture.md` "Data security" | Search of the serialized response finds the four-digit suffix but not the submitted PAN or CVV. |
| FR-051 | MUST | The bank authorization code MUST NOT be exposed in the gateway response and MUST NOT be persisted in the payment record. | Challenge response table omits it; Draft `storage.md` field list omits it | The response contains no `authorization_code`; the database schema has no authorization-code column. This is a proposal recorded in OQ-15. |
| FR-050 | MUST | Status values MUST be spelled and cased exactly `Authorized` and `Declined`. | Challenge response table | No response returns `AUTHORIZED`, `authorized`, or `Declined ` with altered casing/whitespace. |

### Payment retrieval

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-016 | MUST | The gateway MUST expose `GET /payment/{id}` to retrieve a previously made payment by its identifier. | Draft `api.md` "Looking up Payments"; Challenge "Retrieving a payment's details" | A request for an existing payment returns its stored details. |
| FR-017 | MUST | The payment identifier MUST be a UUID; the gateway MUST accept the canonical UUID textual form and MUST persist the identifier as 16 bytes. | Draft `api.md` "Looking up Payments"; Draft `storage.md` "Contents" | A created payment's `id` parses as a UUID; the stored primary key is 16 bytes. |
| FR-018 | MUST | A retrieval path whose identifier is not a valid UUID MUST return HTTP 400 with an error envelope. | Draft `api.md` "Looking up Payments" | `/payment/not-a-uuid`, `/payment/123`, and malformed hyphenation return 400, not 404 or 500. |
| FR-019 | MUST | A retrieval path with a syntactically valid UUID that has no stored payment MUST return HTTP 404 with an error envelope. | Draft `api.md` "Looking up Payments" | A random valid UUID returns 404 and no payment data. |
| FR-020 | MUST | A successful retrieval MUST return the same business fields as payment creation: `id`, `status`, `last_four_card_digits`, `expiry_month`, `expiry_year`, `currency`, and `amount`. | Challenge "Retrieving a payment's details"; Draft `api.md` "Looking up Payments" | The retrieval body matches the original response for the same payment, including status. |
| FR-026 | MUST | `HEAD` MUST use the `GET` path and MUST behave as the corresponding `GET` with the response body omitted and all status and headers retained; this applies to `/health` and `/payment/{id}`. | Draft `api.md` "API Design" | `HEAD /payment/{id}` for an existing payment returns 200 with the same `Content-Type` and length headers as `GET`, and an empty body; missing/malformed IDs return 404/400 with empty bodies; `HEAD /health` returns 200 with no body; `HEAD /payment` has no GET collection resource and returns 405. |

### Health check

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-021 | MUST | `GET /health` MUST return HTTP 200 with JSON `{"status":"pass"}`. | Draft `api.md` "Health check"; IETF draft reference | Response status is 200, `Content-Type` is `application/json+health`, and the body has exactly `status` with value `pass`. |
| FR-022 | MUST | `HEAD /health` MUST return the same status and headers as `GET /health` with an empty body. | Draft `api.md` "Health check" | `HEAD /health` returns 200, `Content-Type: application/json+health`, and no body. |
| FR-023 | MUST | Any method other than `GET` or `HEAD` on `/health` MUST return HTTP 405. | Draft `api.md` "Health check" | `POST /health`, `PUT /health`, `PATCH /health`, `DELETE /health`, and `OPTIONS /health` return 405. |

### HTTP semantics and routing

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-024 | MUST | Requests to routes other than `/payment`, `/payment/{id}`, and `/health` MUST return HTTP 404 with JSON error code `NOT_FOUND`. | Draft `api.md` "API Design" | `GET /unknown`, `POST /unknown`, and `GET /payment/extra/segment` return 404 `NOT_FOUND`. |
| FR-025 | MUST | A method not supported by an existing route MUST return HTTP 405, and a 405 response SHOULD include an informative `Allow` header listing the supported methods. | Draft `api.md` "API Design" | `PUT /payment`, `DELETE /payment`, `PATCH /payment/{id}`, `POST /payment/{id}`, and `POST /health` return 405; each carries `Allow`. |
| FR-027 | MUST | JSON MUST be the request and response data format. | Draft `api.md` "API Design" | Successful and error responses carry JSON; request bodies are parsed as JSON. |
| FR-028 | MUST | The gateway MUST listen locally on port 8090 by default. | Context `application.properties`; Draft `api.md` | `http://localhost:8090/health` responds when the application is running locally. |
| FR-038 | MUST | Merchant authentication and authorisation MUST NOT be required; every request is treated as authorised. | Draft `api.md` "API Design" | Requests with no credentials succeed; no auth header, token, or merchant ID is required. |
| FR-053 | MUST | The idempotency key scope MUST be global because merchant identity is out of scope. | Draft `storage.md`; Draft `api.md` auth note; proposal OQ-22 | Two requests with the same key and hash resolve to one payment regardless of caller. |

### Idempotency

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-029 | MUST | Every payment creation request MUST include an `Idempotency-Key` header of 1 to 64 characters from the allowed set: letters, digits, `-`, `.`, `+`, `/`, and `\`. A missing, empty, over-length, or disallowed-character key MUST return HTTP 400 and persist nothing. | Draft `storage.md` "Contents"; developer decision | Missing key returns 400; `""` returns 400; a 65-character key returns 400; a key containing a space, `_`, or `@` returns 400; a 64-character allowed key is accepted. |
| FR-030 | MUST | If a stored payment has the same idempotency key and the same request hash, the gateway MUST NOT call the bank again and MUST return the previous result; a final payment returns HTTP 201 with its body, and a still-pending payment returns HTTP 409 `PAYMENT_IN_PROGRESS`. | Draft `storage.md` "Contents"; pending behaviour proposed OQ-14 | A repeated identical request makes zero additional bank calls; a final payment returns the same body with HTTP 201; a repeat while the first call is outstanding returns 409 and does not call the bank a second time. |
| FR-031 | MUST | If a stored payment has the same idempotency key but a different request hash, the gateway MUST return HTTP 422 Unprocessable Content with error code `IDEMPOTENCY_KEY_CONFLICT` and MUST NOT call the bank. | Draft `storage.md` "Contents"; developer decision | Reusing a key with a different amount/card/CVV/currency/expiry returns 422 `IDEMPOTENCY_KEY_CONFLICT`; the original payment is unchanged; no bank call occurs. |
| FR-032 | MUST | Idempotency lookup MUST occur after validation and before persistence of a new payment and before any bank call. | Draft `api.md` "Making Payments" | An invalid request with a previously used key still returns 400 and does not trigger a replay or conflict. A valid new key persists exactly one row. |
| FR-047 | MUST | The storage layer MUST enforce at most one payment per idempotency key with a uniqueness constraint. | Draft `storage.md` "Contents"; proposal OQ-25 | A direct attempt to insert a second row with an existing key fails; the API resolves the race without creating two payments. |
| FR-054 | SHOULD | Concurrent requests with the same key and hash SHOULD resolve to one bank call and one payment; at most one request performs the bank call, and the others replay or return an in-progress conflict. | Draft `architecture.md` "Idempotency"; proposal OQ-14, OQ-25 | Two simultaneous identical requests result in one payment row and at most one bank call; no duplicate charges. |

### Bank integration

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-033 | MUST | The gateway MUST call the bank with HTTP `POST http://localhost:8080/payments` and JSON fields `card_number`, `expiry_date`, `currency`, `amount`, and `cvv`. | Challenge "Calling the simulator"; simulator imposter | The outbound request has the exact method, path, and field names; `expiry_date` is `MM/YYYY`; `amount` is the unchanged minor-unit integer. |
| FR-034 | MUST | The gateway MUST map bank HTTP 200 with `authorized: true` to `Authorized` and bank HTTP 200 with `authorized: false` to `Declined`. | Challenge "Bank simulator"; simulator imposter | Simulator cards ending in an odd digit produce `Authorized`; cards ending in a non-zero even digit produce `Declined`; cards ending in zero do not produce a final status. |
| FR-035 | MUST | When the bank is unavailable or returns an unexpected response, the gateway MUST leave the payment pending and return an error envelope; the proposed mapping is HTTP 503 `BANK_UNAVAILABLE` for bank 503 or transport failure and HTTP 502 `BANK_ERROR` for malformed or unexpected bank responses. | Draft `architecture.md` "Clear communication"; Challenge bank 503 behaviour; proposal OQ-12 | A card ending in zero or an unreachable bank yields no final status; the row remains null-status; the merchant receives the proposed error code; no retry is made. |
| FR-056 | SHOULD | The gateway SHOULD NOT automatically retry a bank call within the same request. | Draft `architecture.md` "Idempotency"; proposal OQ-12 | A failed bank call results in one outbound attempt, not a retry loop. |

### Error reporting

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-036 | MUST | Every non-2xx JSON response MUST contain a plain-English `message` and a machine-readable `error`; validation responses SHOULD include field-level `details`. | Draft `architecture.md` "Clear communication" | A 400 response contains a readable message plus a stable code; an automated client can branch on `error` without parsing prose. |
| FR-037 | SHOULD | The gateway SHOULD use the stable error-code vocabulary defined in `api.md` and MUST NOT change codes between equivalent error cases. | Draft `architecture.md` "Clear communication"; proposal OQ-16 | The same validation failure always returns the same code; tests assert codes rather than only messages. |
| FR-039 | MUST | No response, including an error response, exception message, or `details` entry, may contain a full card number or CVV. | Challenge "Card number" note; Draft `architecture.md` "Data security" | Scanning all responses from negative tests finds no 14-19 digit PAN and no submitted CVV. |

### Persistence and data protection

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| FR-040 | MUST | The gateway MUST NOT persist a full card number or CVV in any form, including a database column, file, cache, or serialized object; only the last four digits and a salted hash may be stored. | Draft `architecture.md` "Data security"; Draft `storage.md` "Contents" | The schema has no PAN/CVV column; a database dump contains no submitted PAN or CVV; the card suffix and request hash are present. |
| FR-041 | MUST | The gateway MUST NOT log a full card number or CVV at any log level, and MUST NOT include them in exception messages. | Draft `architecture.md` "Data security"; proposal OQ-32 | Captured application logs from valid and invalid payments contain no PAN and no CVV; the request hash, payment ID, and last four digits MAY appear. |
| FR-042 | MUST | The request hash MUST be a SHA-256 digest over the full card number, expiry, CVV, currency, and amount, salted with a fixed string, using a documented canonical concatenation. | Draft `storage.md` "Hashing"; proposal OQ-21 | Identical canonical inputs produce the same hash; a change to any component produces a different hash; the hash is 64 lowercase hexadecimal characters; the full input is not recoverable from stored data. |
| FR-043 | SHOULD | Payments SHOULD be stored in SQLite using direct SQL statements; no ORM or database server may be used. | Draft `storage.md` introduction | The repository contains SQL statements against a SQLite datasource and no ORM dependency or entity-mapping layer. |
| FR-044 | MUST | The gateway MUST generate a unique UUID for each new payment and store it as a 16-byte primary key. | Draft `storage.md` "Contents"; Challenge ID format note | Two created payments have different IDs; the stored key length is 16 bytes; the API returns the canonical UUID string. |
| FR-045 | MUST | The gateway MUST persist the payment request time for archival purposes. | Draft `storage.md` "Contents" | Each row has a timestamp recorded before or at persistence; the timestamp is retained after the status becomes final. |
| FR-055 | MUST | The gateway MUST initialise the SQLite schema at startup with idempotent DDL; if the database cannot be opened or initialised, startup MUST fail rather than serve requests without persistence. | Draft `storage.md` introduction; proposal OQ-23 | Starting twice against the same database succeeds; existing rows are preserved; no manual schema step is required; an unopenable database prevents the application from serving requests. |

## Non-functional requirements

| ID | Level | Requirement | Source | Acceptance criteria |
| --- | --- | --- | --- | --- |
| NFR-001 | MUST | The project MUST compile with JDK 17 using the repository's Gradle build. | Challenge "Implementation considerations"; Context `README.md`, `../../AGENTS.md` | `./gradlew assemble` completes successfully from a clean checkout. |
| NFR-002 | MUST | The implementation MUST be covered by automated tests, including unit tests and end-to-end API tests. | Challenge "Implementation considerations" | The build runs tests; the requirement-to-test matrix in `testing.md` is covered; validation, idempotency, retrieval, routing, and bank outcomes have tests. |
| NFR-003 | MUST | The design MUST be simple and maintainable and MUST avoid over-engineering. | Challenge "Implementation considerations" | The solution has a small number of focused components; no speculative abstractions, message brokers, microservices, or unused extension points are introduced. |
| NFR-004 | MUST | The API design and architecture MUST focus on the functional requirements. | Challenge "Implementation considerations" | Every endpoint and component can be traced to a requirement in this document; no extra product features are present. |
| NFR-005 | MUST | The submission MUST document key design considerations and assumptions. | Challenge "Documentation"; `docs/specs/` | This specification and `open-questions.md` record the decisions, trade-offs, and assumptions; the developer can add a short submission note referencing them. |
| NFR-006 | MUST | The gateway MUST be locally operational against the supplied bank simulator. | Challenge "Bank simulator", "Starting the simulator"; Context `../../AGENTS.md`, `docker-compose.yml` | With the simulator running on port 8080 and the gateway on 8090, real HTTP payment and retrieval flows succeed. |
| NFR-007 | MUST | Card-data protection MUST be enforced by design, not only by convention. | Draft `architecture.md` "Data security" | The model and schema omit PAN/CVV fields; validation and serialization only expose the suffix; logging statements cannot receive the full PAN/CVV. |
| NFR-008 | SHOULD | SQLite's local-write performance and resilience trade-off is accepted for deployment simplicity. | Draft `storage.md` introduction | The implementation uses a single local database file; no database server is required; the trade-off is documented. |
| NFR-009 | SHOULD | Data access MUST use direct SQL without an ORM. | Draft `storage.md` introduction | Repository code issues SQL directly; no JPA/Hibernate/ORM mapping is used. |
| NFR-010 | SHOULD | Tests SHOULD be deterministic and isolated, including controllable time for expiry validation and isolated storage for each test. | Challenge "automated tests"; Draft `storage.md` | Tests do not depend on the wall clock or share payment rows; the same test suite passes repeatedly. |
| NFR-011 | SHOULD | External calls SHOULD be bounded by a configured timeout, and sensitive data MUST NOT be logged even on failure. | Draft `architecture.md` "Clear communication"; proposal OQ-12 | A hanging simulator eventually produces the bank-failure response; failure logs contain no PAN/CVV. |
| NFR-012 | SHOULD | The service SHOULD provide OpenAPI documentation; Swagger UI is not a key deliverable. | Challenge "Documentation"; Context `README.md`; developer decision | An OpenAPI document describes the implemented routes and schemas; no Swagger UI feature work is required. |

## Cross-cutting acceptance criteria

1. A valid payment with an odd-ending simulator card returns `200` and `Authorized`, stores exactly one pending-then-final row, and returns only the last four card digits.
2. A valid payment with a non-zero even-ending simulator card returns `200` and `Declined`, stores exactly one final row, and returns only the last four card digits.
3. A valid payment with a zero-ending simulator card returns the bank-failure error, leaves the row pending, and does not fabricate a status.
4. A repeated request with the same key and hash triggers no second bank call and returns the original result with HTTP 200.
5. A repeated request with the same key but a different hash returns 422 and leaves the original payment unchanged.
6. Every invalid-field case returns 400, persists nothing, and calls no bank.
7. Retrieval of a created payment returns the same fields and status; retrieval of a random valid UUID returns 404; a malformed UUID returns 400.
8. Unknown routes return 404 `NOT_FOUND`; unsupported methods return 405 with `Allow`; all `OPTIONS` requests return 405; `HEAD` mirrors `GET` without a body; `/health` returns `{"status":"pass"}`.
9. No response, database dump, or log contains the submitted PAN or CVV.
10. The project compiles, its automated tests pass, and OpenAPI documentation is provided as a SHOULD.
