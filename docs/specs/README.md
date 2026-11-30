# Payment Gateway Specification

## Purpose

This specification defines the payment gateway that merchants call to process and retrieve card payments. It is the authoritative implementation target for the Java challenge repository. It normalises the developer notes in `docs/draft/` against the official Checkout.com engineering assessment and records every unresolved point for developer review.

This document is authored for reviewers and implementers. It does not contain production code, tests, build configuration, or task plans.

## Status

**Draft for developer review.** Decisions taken by the developer have been incorporated. Remaining ambiguities are listed in [`open-questions.md`](open-questions.md); all other behaviour in this document is the implementation target.

## Sources examined

| Source | Location | Status |
| --- | --- | --- |
| Challenge specification | `https://raw.githubusercontent.com/cko-recruitment/.github/main/profile/README.md` | Read in full on 2026-11-30. |
| Draft API notes | `docs/draft/api.md` | Read in full. |
| Draft architecture notes | `docs/draft/architecture.md` | Read in full. |
| Draft storage notes | `docs/draft/storage.md` | Read in full. |
| Project context | `../../AGENTS.md` | Read; scope and command context only. |
| Repository layout | `README.md` | Read; JDK 17, Docker, Swagger UI URL. |
| Local gateway port | `src/main/resources/application.properties` | Read; `server.port=8090`. |
| Bank simulator container | `docker-compose.yml` | Read; Mountebank on ports 2525 and 8080. |
| Bank simulator contract | `imposters/bank_simulator.ejs` | Read; confirms the challenge simulator behaviour. |
| Existing skeleton | `src/**`, `src/test/**` | Read for reconciliation only. Never treated as a requirement. |

The challenge page references the ISO 4217 currency list and the IETF health-check draft (`draft-inadarei-api-health-check-06`). Those pages were **not** fetched, per instructions. Only the constraints stated by the sources are recorded.

## Scope

### In scope

- A JSON HTTP API for merchants.
- Creating a card payment through `POST /payment`.
- Validating card, expiry, currency, amount, CVV, and idempotency input.
- Calling the acquiring bank simulator and returning `Authorized` or `Declined`.
- Rejecting invalid requests without calling the bank.
- Idempotent retries using an idempotency key and a salted request hash.
- Persisting payment attempts in SQLite using direct SQL.
- Retrieving a payment by its identifier.
- A health-check endpoint following the initial scope of the IETF health-check draft.
- `HEAD` semantics and explicit unsupported-route / disallowed-method behaviour.
- Card-data protection: no full card number or CVV may be stored, returned, or logged.
- Automated unit and end-to-end tests and local operation against the simulator.
- Design documentation and assumptions.
- OpenAPI documentation of the service (SHOULD); Swagger UI is not a deliverable.

### Out of scope

- Merchant authentication, authorisation, API keys, and merchant identity.
- CORS; all `OPTIONS` requests return 405 without CORS headers.
- Real acquiring-bank integration or real card-network connectivity.
- Storing or returning full card numbers, CVV, or any reversible card data.
- Refunds, voids, captures, partial payments, recurring payments, and payouts.
- Currencies beyond `GBP`, `USD`, and `EUR`.
- Minor-currency exponents other than two decimal places.
- Multi-merchant isolation, rate limiting, fraud scoring, 3-D Secure, and PCI certification.
- Retention jobs, deletion APIs, reporting APIs, and operational metrics beyond health.
- A database server, ORM, or migration framework.
- Modifying the supplied bank simulator configuration in `imposters/` or its `docker-compose.yml` wiring; the simulator is a fixed test double.
- Swagger UI as a deliverable.

## Document map

| Document | Purpose |
| --- | --- |
| [`README.md`](README.md) | Orientation, decisions, assumptions, and requirement index. |
| [`requirements.md`](requirements.md) | Actors, user stories, functional and non-functional requirements with stable IDs and acceptance criteria. |
| [`api.md`](api.md) | Endpoints, methods, headers, schemas, status codes, error envelope, and examples. |
| [`architecture.md`](architecture.md) | Components, request flows, idempotency, bank calls, validation, error reporting, and card-data protection. |
| [`storage.md`](storage.md) | SQLite schema, indexes, repository operations, hashing, retention, and forbidden data. |
| [`testing.md`](testing.md) | Test strategy, requirement-to-test matrix, and required positive and negative cases. |
| [`open-questions.md`](open-questions.md) | Remaining ambiguities and proposed resolutions requiring developer review. |

## Glossary

| Term | Definition |
| --- | --- |
| **Acquiring bank** | The institution that authorises or declines a card payment. In this project it is represented by the supplied bank simulator. |
| **Authorized** | Payment status returned when the bank authorises the payment. |
| **Bank simulator** | The Mountebank test double listening on `http://localhost:8080`, with a single `POST /payments` route. |
| **Card suffix** | The last four digits of the card number; returned as `last_four_card_digits` and the only card-number data permitted in responses and storage. |
| **CVV** | Card verification value, 3-4 numeric characters. It is transient input only and MUST NOT be stored, returned, or logged. |
| **Declined** | Payment status returned when the bank declines the payment. |
| **Idempotency key** | A caller-supplied, case-sensitive string of 1-32 characters from the allowed identifier set, used for safe retries. |
| **Minor currency unit** | The smallest unit of a currency; for this project all supported currencies are assumed to have two decimal places. |
| **PAN** | Primary account number, i.e. the full card number. It MUST NOT be stored, returned, or logged. |
| **Pending** | Internal state of a payment that has been persisted but has no final bank status yet. Represented by a null status. |
| **Rejected** | Challenge-level outcome for invalid information. In this project it is represented by an HTTP 400 validation error and no persisted payment. |
| **Request hash** | Salted SHA-256 digest of canonical payment input, used to compare idempotent requests without storing card data. |
| **Salted hash** | A one-way digest computed over input plus a fixed salt string. |
| **UUID** | Universally Unique Identifier; the external payment identifier format selected by the draft. |

## Route note

The gateway API uses `/payment` for creation and `/payment/{id}` for retrieval, matching the current developer-adjusted specification. The supplied bank simulator is a separate service and remains on `POST http://localhost:8080/payments` exactly as required by the challenge. The two paths MUST NOT be conflated.

## Key decisions

| # | Decision | Source | Status |
| --- | --- | --- | --- |
| D-01 | Use SQLite with a small schema and direct SQL, not the challenge's optional test-double repository. | Draft `storage.md` | Decided. The trade-off is local-write performance and resilience versus deployment simplicity; simplicity is prioritised. |
| D-02 | Expose `POST /payment`, `GET /payment/{id}`, and `GET`/`HEAD /health` on local port `8090`. | Draft `api.md`; `application.properties`; developer route adjustment | Decided. |
| D-03 | Use UUID payment identifiers, stored as 16 bytes. | Draft `storage.md`; challenge permits any ID format | Decided by draft. |
| D-04 | Reject invalid input with HTTP 400, a machine-readable error code, and a plain-English message; do not persist and do not call the bank. | Draft `api.md`, `architecture.md`; challenge "Rejected" outcome | Decided by draft. |
| D-05 | Require an `Idempotency-Key` header of 1-32 allowed characters; replay a final payment when key and request hash match. | Draft `storage.md`; developer decision | Decided. |
| D-06 | Compute the request hash as salted SHA-256 over full card number, expiry, CVV, currency, and amount; never persist the full PAN or CVV. | Draft `storage.md`, `architecture.md` | Decided by draft. Exact canonicalisation and salt remain in OQ-21. |
| D-07 | Persist a pending payment before calling the bank and update it to `Authorized` or `Declined` after the reply. | Draft `api.md`, `storage.md` | Decided by draft. |
| D-08 | Support exactly `GBP`, `USD`, and `EUR`, matched case-insensitively and canonicalised to uppercase. | Challenge currency rule; developer decision | Decided. |
| D-09 | Use the challenge's field naming in snake_case: `card_number`, `expiry_month`, `expiry_year`, `currency`, `amount`, `cvv`; responses use `id`, `status`, `last_four_card_digits`, `expiry_month`, `expiry_year`, `currency`, `amount`. | Challenge description; developer decision | Decided. Skeleton naming is ignored. |
| D-10 | Return `200 OK` for a new payment and for an idempotent replay; return `422 Unprocessable Content` for a key/hash mismatch. | Developer decision | Decided. Pending replay remains in OQ-14. |
| D-11 | Map bank unavailability to `503 Service Unavailable` and unexpected bank responses to `502 Bad Gateway`, leaving the payment pending. | Draft requires clear connection errors; exact codes unspecified | Proposed in OQ-12. |
| D-12 | Do not implement authentication or CORS; all `OPTIONS` requests return 405. | Draft `api.md`; developer decision | Decided. |
| D-13 | Provide OpenAPI documentation as a SHOULD; Swagger UI is not a deliverable. | Developer decision | Decided. |

## Assumptions

These are visible so reviewers can confirm them. Items that still require a decision map to [`open-questions.md`](open-questions.md).

| # | Assumption | Related question |
| --- | --- | --- |
| A-01 | Request fields are `card_number`, `expiry_month`, `expiry_year`, `currency`, `amount`, `cvv`. Response fields are `id`, `status`, `last_four_card_digits`, `expiry_month`, `expiry_year`, `currency`, `amount`. | None |
| A-02 | `card_number` and `cvv` are JSON strings; `amount`, `expiry_month`, and `expiry_year` are JSON integers. Amount is 1-100,000,000 minor units inclusive. | None |
| A-03 | The idempotency key is sent in an `Idempotency-Key` header, is required, and is globally scoped because merchant identity is out of scope. Allowed characters are letters, digits, `-`, `.`, `+`, `/`, and `\`. | OQ-22 |
| A-04 | Supported currencies are `GBP`, `USD`, and `EUR`, matched case-insensitively and stored/returned in uppercase. | None |
| A-05 | A card is valid through the end of its expiry month; the current month is accepted and any earlier month is rejected. | None |
| A-06 | Expiry year is a four-digit calendar year; the bank receives `MM/YYYY` with a zero-padded month. | None |
| A-07 | A new payment returns `200 OK`; an idempotent replay returns `200 OK` with the original body. | None |
| A-08 | A key/hash mismatch returns `422 Unprocessable Content` with error code `IDEMPOTENCY_KEY_CONFLICT`. | None |
| A-09 | Retrieval of a pending payment returns `200 OK` with `status: null`; this is a deviation from the challenge's final-status-only response and is flagged. | OQ-11 |
| A-10 | Error responses use `error_code`, `message`, and optional `details[]`; the code vocabulary is proposed in `api.md`. | OQ-16 |
| A-11 | The SQLite database is a configurable local file created at startup; tests may use an isolated or in-memory database. | OQ-23 |
| A-12 | No automatic retry of bank calls is performed; a failed bank call leaves the payment pending. | OQ-12 |
| A-13 | Full PAN and CVV exist only in request memory and in the bank request; they are never persisted or logged. | OQ-32 |

## Requirement index

Functional requirements are defined in [`requirements.md`](requirements.md). The index below is the canonical list of IDs; each ID is referenced by `api.md`, `architecture.md`, `storage.md`, and `testing.md` where relevant.

| ID | Title | Level |
| --- | --- | --- |
| FR-001 | Create payment endpoint | MUST |
| FR-002 | Return Authorized outcome | MUST |
| FR-003 | Return Declined outcome | MUST |
| FR-004 | Rejected outcome for invalid input | MUST |
| FR-005 | Required payment fields | MUST |
| FR-006 | Card number validation | MUST |
| FR-007 | Expiry month validation | MUST |
| FR-008 | Expiry year and future validation | MUST |
| FR-009 | Currency validation | MUST |
| FR-010 | Amount validation | MUST |
| FR-011 | CVV validation | MUST |
| FR-012 | Payment response fields | MUST |
| FR-013 | Last-four-only card data | MUST |
| FR-014 | Persist pending before bank call | MUST |
| FR-015 | Persist final status | MUST |
| FR-016 | Retrieve payment endpoint | MUST |
| FR-017 | UUID payment identifier | MUST |
| FR-018 | Malformed payment ID handling | MUST |
| FR-019 | Unknown payment handling | MUST |
| FR-020 | Retrieval response fields | MUST |
| FR-021 | Health check GET | MUST |
| FR-022 | Health check HEAD | MUST |
| FR-023 | Health check method rejection | MUST |
| FR-024 | Unsupported route handling | MUST |
| FR-025 | Disallowed method and Allow header | MUST |
| FR-026 | HEAD mirrors GET | MUST |
| FR-027 | JSON request and response media type | MUST |
| FR-028 | Local base URL and port | MUST |
| FR-029 | Idempotency key requirement | MUST |
| FR-030 | Idempotent replay | MUST |
| FR-031 | Idempotency key conflict | MUST |
| FR-032 | Idempotency lookup ordering | MUST |
| FR-033 | Bank request contract | MUST |
| FR-034 | Bank outcome mapping | MUST |
| FR-035 | Bank failure handling | MUST |
| FR-036 | Error envelope | MUST |
| FR-037 | Error code vocabulary | SHOULD |
| FR-038 | No merchant authentication | MUST |
| FR-039 | No full card data in responses | MUST |
| FR-040 | No full card data in storage | MUST |
| FR-041 | No full card data in logs | MUST |
| FR-042 | Salted SHA-256 request hash | MUST |
| FR-043 | SQLite with direct SQL | MUST |
| FR-044 | Payment ID generation and storage | MUST |
| FR-045 | Request timestamp persistence | MUST |
| FR-046 | Pending and final status persistence | MUST |
| FR-047 | Idempotency key uniqueness | MUST |
| FR-048 | Payment archival retention | SHOULD |
| FR-049 | Minor-currency amount | MUST |
| FR-050 | Status value spelling and casing | MUST |
| FR-051 | Bank authorization code handling | MUST |
| FR-052 | Malformed JSON handling | MUST |
| FR-053 | Idempotency key scope | MUST |
| FR-054 | Concurrent duplicate request handling | SHOULD |
| FR-055 | Schema initialisation at startup | MUST |
| FR-056 | No automatic bank retry | SHOULD |
| FR-057 | Aggregate validation errors | MUST |
| NFR-001 | Compilable Java project | MUST |
| NFR-002 | Automated test coverage | MUST |
| NFR-003 | Simple and maintainable design | MUST |
| NFR-004 | Functional API design and architecture | MUST |
| NFR-005 | Design documentation | MUST |
| NFR-006 | Local operability against the simulator | MUST |
| NFR-007 | Card-data security | MUST |
| NFR-008 | SQLite trade-off accepted | SHOULD |
| NFR-009 | Direct SQL without ORM | MUST |
| NFR-010 | Deterministic and isolated tests | SHOULD |
| NFR-011 | Bounded external calls and sensitive logging | SHOULD |
| NFR-012 | OpenAPI documentation | SHOULD |

**Counts:** 57 functional requirements and 12 non-functional requirements. 8 are `SHOULD`; the remainder are `MUST`. No `MAY` requirements are used because the sources do not grant optional behaviour beyond what is recorded here.

## How to review this specification

1. Read [`requirements.md`](requirements.md) first; it is the normative source for behaviour.
2. Check [`api.md`](api.md) for the decided field names, status codes, and examples.
3. Check [`storage.md`](storage.md) for the SQLite schema and the forbidden-data rules. Confirm that no column can hold a full PAN or CVV.
4. Check [`architecture.md`](architecture.md) for ordering guarantees: validation, idempotency, persistence, bank call, and status update.
5. Read [`open-questions.md`](open-questions.md) and resolve the remaining developer decisions marked **Blocking** before implementation.
6. Use [`testing.md`](testing.md) as the acceptance checklist. A requirement is not complete until its mapped tests exist and the project compiles.

### Review priorities

- **Highest impact:** pending-payment retrieval, bank-failure mapping, hash canonicalisation, request-hash salt, and rejected-attempt persistence.
- **Security-critical:** no PAN/CVV in logs, storage, responses, exception messages, or test fixtures; salted hashing canonicalisation.
- **Contract-critical:** `HEAD` behaviour, 404/405/422 responses, `Allow` headers, and the simulator's `/payments` request shape.

## Skeleton reconciliation

The existing code under `src/` is a partial placeholder and is **not** a source of requirements. Its `GET /payment/{id}` route matches the chosen gateway route, but the skeleton has no `POST /payment`, stores payments in an in-memory `HashMap`, omits the full card number from `PostPaymentRequest`, and its request `toString()` includes the CVV. These are implementation gaps to be resolved, not decisions to preserve. They are listed in [`open-questions.md`](open-questions.md) as reconciliation notes.
