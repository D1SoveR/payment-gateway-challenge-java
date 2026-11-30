# Payment Gateway Specification

## Purpose

This specification defines the payment gateway that merchants call to process and retrieve card payments. It is the authoritative implementation target for the Java challenge repository. It normalises the developer notes in `docs/draft/` against the official Checkout.com engineering assessment and records every unresolved point for developer review.

This document is authored for reviewers and implementers. It does not contain production code, tests, build configuration, or task plans.

## Status

**Draft for developer review.** All mandatory challenge requirements and all substantive draft decisions have been captured. Items marked as assumptions or proposals are deliberately visible because the sources do not specify them; they are listed in [`open-questions.md`](open-questions.md) and require a developer decision before or during implementation.

## Sources examined

| Source | Location | Status |
| --- | --- | --- |
| Challenge specification | `https://raw.githubusercontent.com/cko-recruitment/.github/main/profile/README.md` | Read in full on 2026-11-30. |
| Draft API notes | `docs/draft/api.md` | Read in full. |
| Draft architecture notes | `docs/draft/architecture.md` | Read in full. |
| Draft storage notes | `docs/draft/storage.md` | Read in full. |
| Project context | `AGENT.md` | Read; scope and command context only. |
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

### Out of scope

- Merchant authentication, authorisation, API keys, and merchant identity.
- CORS and `OPTIONS` preflight handling.
- Real acquiring-bank integration or real card-network connectivity.
- Storing or returning full card numbers, CVV, or any reversible card data.
- Refunds, voids, captures, partial payments, recurring payments, and payouts.
- Currencies beyond the supported set of at most three ISO 4217 codes.
- Minor-currency exponents other than two decimal places.
- Multi-merchant isolation, rate limiting, fraud scoring, 3-D Secure, and PCI certification.
- Retention jobs, deletion APIs, reporting APIs, and operational metrics beyond health.
- A database server, ORM, or migration framework.
- Modifying the supplied bank simulator configuration in `imposters/` or its `docker-compose.yml` wiring; the simulator is a fixed test double.

## Document map

| Document | Purpose |
| --- | --- |
| [`README.md`](README.md) | Orientation, decisions, assumptions, and requirement index. |
| [`requirements.md`](requirements.md) | Actors, user stories, functional and non-functional requirements with stable IDs and acceptance criteria. |
| [`api.md`](api.md) | Endpoints, methods, headers, schemas, status codes, error envelope, and examples. |
| [`architecture.md`](architecture.md) | Components, request flows, idempotency, bank calls, validation, error reporting, and card-data protection. |
| [`storage.md`](storage.md) | SQLite schema, indexes, repository operations, hashing, retention, and forbidden data. |
| [`testing.md`](testing.md) | Test strategy, requirement-to-test matrix, and required positive and negative cases. |
| [`open-questions.md`](open-questions.md) | Every ambiguity, contradiction, assumption, and proposed resolution requiring developer review. |

## Glossary

| Term | Definition |
| --- | --- |
| **Acquiring bank** | The institution that authorises or declines a card payment. In this project it is represented by the supplied bank simulator. |
| **Authorized** | Payment status returned when the bank authorises the payment. |
| **Bank simulator** | The Mountebank test double listening on `http://localhost:8080`, with a single `POST /payment` route. |
| **Card suffix** | The last four digits of the card number; the only card-number data permitted in responses and storage. |
| **CVV** | Card verification value, 3-4 numeric characters. It is transient input only and MUST NOT be stored, returned, or logged. |
| **Declined** | Payment status returned when the bank declines the payment. |
| **Idempotency key** | A caller-supplied string of up to 32 characters identifying a payment attempt for safe retries. |
| **Minor currency unit** | The smallest unit of a currency; for this project all supported currencies are assumed to have two decimal places. |
| **PAN** | Primary account number, i.e. the full card number. It MUST NOT be stored, returned, or logged. |
| **Pending** | Internal state of a payment that has been persisted but has no final bank status yet. Represented by a null status. |
| **Rejected** | Challenge-level outcome for invalid information. In this project it is represented by an HTTP 400 validation error and no persisted payment. |
| **Request hash** | Salted SHA-256 digest of canonical payment input, used to compare idempotent requests without storing card data. |
| **Salted hash** | A one-way digest computed over input plus a fixed salt string. |
| **UUID** | Universally Unique Identifier; the external payment identifier format selected by the draft. |

## Key decisions

| # | Decision | Source | Status |
| --- | --- | --- | --- |
| D-01 | Use SQLite with a small schema and direct SQL, not the challenge's optional test-double repository. | Draft `storage.md` | Decided by draft. The trade-off is local-write performance and resilience versus deployment simplicity; simplicity is prioritised. |
| D-02 | Expose `POST /payment`, `GET /payment/{id}`, and `GET`/`HEAD /health` on local port `8090`. | Draft `api.md`; `application.properties` | Decided by draft and local config. |
| D-03 | Use UUID payment identifiers, stored as 16 bytes. | Draft `storage.md`; challenge permits any ID format | Decided by draft. |
| D-04 | Reject invalid input with HTTP 400, a machine-readable error code, and a plain-English message; do not persist and do not call the bank. | Draft `api.md`, `architecture.md`; challenge "Rejected" outcome | Decided by draft. |
| D-05 | Require an idempotency key of 1-32 characters and replay the previous result when key and request hash match. | Draft `storage.md` | Decided by draft. Transport and conflict status are proposed and listed in open questions. |
| D-06 | Compute the request hash as salted SHA-256 over full card number, expiry, CVV, currency, and amount; never persist the full PAN or CVV. | Draft `storage.md`, `architecture.md` | Decided by draft. Exact canonicalisation and salt require confirmation. |
| D-07 | Persist a pending payment before calling the bank and update it to `Authorized` or `Declined` after the reply. | Draft `api.md`, `storage.md` | Decided by draft. |
| D-08 | Support at most three ISO 4217 currency codes; proposed set is `GBP`, `USD`, `EUR`. | Challenge currency rule; draft is silent on the set | Proposed. Listed in open questions. |
| D-09 | Use snake_case JSON field names and an `Idempotency-Key` request header. | Sources do not name gateway fields; simulator uses snake_case | Proposed. Listed in open questions. |
| D-10 | Return `201 Created` for a new payment, `200 OK` for an idempotent replay, and `409 Conflict` for a key/hash mismatch. | Draft implies conflict but does not name a status | Proposed. Listed in open questions. |
| D-11 | Map bank unavailability to `503 Service Unavailable` and unexpected bank responses to `502 Bad Gateway`, leaving the payment pending. | Draft requires clear connection errors; exact codes unspecified | Proposed. Listed in open questions. |
| D-12 | Do not implement authentication or CORS. | Draft `api.md` | Decided by draft. |

## Assumptions

These are visible so reviewers can accept or change them. Each maps to an item in [`open-questions.md`](open-questions.md).

| # | Assumption | Related question |
| --- | --- | --- |
| A-01 | Gateway request body uses `card_number`, `expiry_month`, `expiry_year`, `currency`, `amount`, `cvv`. Response uses `id`, `status`, `card_number_last_four`, `expiry_month`, `expiry_year`, `currency`, `amount`. | OQ-05 |
| A-02 | `card_number` and `cvv` are JSON strings so leading zeros are preserved; amount and expiry components are JSON integers. | OQ-05, OQ-09, OQ-10 |
| A-03 | The idempotency key is sent in an `Idempotency-Key` header, is required, and is globally scoped because merchant identity is out of scope. | OQ-01, OQ-02, OQ-22 |
| A-04 | Supported currencies are `GBP`, `USD`, `EUR`, matched case-sensitively as uppercase ISO 4217 codes. | OQ-06 |
| A-05 | A card is valid through the end of its expiry month; the current month is accepted and any earlier month is rejected. | OQ-07 |
| A-06 | Expiry year is a four-digit calendar year; the bank receives `MM/YYYY` with a zero-padded month. | OQ-08 |
| A-07 | A new payment returns `201 Created`; an idempotent replay returns `200 OK` with the original body. | OQ-04 |
| A-08 | A key/hash mismatch returns `409 Conflict` with error code `IDEMPOTENCY_KEY_CONFLICT`. | OQ-03 |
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
| FR-008 | Expiry future validation | MUST |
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
| FR-025 | Disallowed method handling | MUST |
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

**Counts:** 57 functional requirements and 11 non-functional requirements. 7 are `SHOULD`; the remainder are `MUST`. No `MAY` requirements are used because the sources do not grant optional behaviour beyond what is recorded here.

## How to review this specification

1. Read [`requirements.md`](requirements.md) first; it is the normative source for behaviour.
2. Check [`api.md`](api.md) for field names, status codes, and examples. Every proposed name is flagged in [`open-questions.md`](open-questions.md).
3. Check [`storage.md`](storage.md) for the SQLite schema and the forbidden-data rules. Confirm that no column can hold a full PAN or CVV.
4. Check [`architecture.md`](architecture.md) for ordering guarantees: validation, idempotency, persistence, bank call, and status update.
5. Read [`open-questions.md`](open-questions.md) and resolve the developer decisions marked **Blocking** before implementation. Non-blocking proposals can be accepted by default by updating the decision log.
6. Use [`testing.md`](testing.md) as the acceptance checklist. A requirement is not complete until its mapped tests exist and the project compiles.

### Review priorities

- **Highest impact:** idempotency key transport and conflict semantics, POST success status, pending-payment retrieval, bank-failure mapping, and currency set.
- **Security-critical:** no PAN/CVV in logs, storage, responses, exception messages, or test fixtures; salted hashing canonicalisation.
- **Contract-critical:** request/response field names and types, `HEAD` behaviour, 404/405 behaviour, and simulator request shape.

## Skeleton reconciliation

The existing code under `src/` is a partial placeholder and is **not** a source of requirements. It currently differs from this specification in several ways: it exposes `GET /payment/{id}` rather than `GET /payment/{id}`, has no `POST /payment`, stores payments in an in-memory `HashMap`, omits the full card number from `PostPaymentRequest`, and its request `toString()` includes the CVV. These are implementation gaps to be resolved, not decisions to preserve. They are listed in [`open-questions.md`](open-questions.md) as reconciliation notes.
