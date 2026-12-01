# Open Questions

This document records every ambiguity, contradiction, assumption, and proposed API name or status code that is not fixed by the challenge page or the draft notes. The specifications use the **proposed resolution** as the default so that implementation can proceed. A developer must explicitly accept or change each item.

## How to use this document

| Field | Meaning |
| --- | --- |
| **Impact** | `Blocking` means the API contract or a core flow cannot be finalised without a decision. `High` means a wrong choice causes visible contract or data problems. `Medium` affects edge cases or operability. `Low` affects documentation or presentation. |
| **Proposed resolution** | The default already written into `requirements.md`, `api.md`, `architecture.md`, `storage.md`, and `testing.md`. |
| **Decision needed** | The specific developer decision to record. Accepting the proposal requires no document change; changing it requires updating every affected document and test. |

Source abbreviations are the same as in [`requirements.md`](requirements.md): `CHALLENGE`, `DRAFT api.md`, `DRAFT architecture.md`, `DRAFT storage.md`, `CONTEXT`.

## Summary of blocking items

| ID | Topic | Impact |
| --- | --- | --- |
| OQ-01 | Idempotency key transport and name | Blocking |
| OQ-04 | `POST /payment` success and replay status codes | Blocking |
| OQ-05 | JSON field names and types | Blocking |
| OQ-06 | Supported currency set and casing | Blocking |
| OQ-11 | Retrieval of a pending payment | Blocking |
| OQ-12 | Bank-failure HTTP mapping | Blocking |
| OQ-14 | Replay while the original is pending | Blocking |
| OQ-16 | Error envelope names and code vocabulary | Blocking |
| OQ-19 | `GET`/`HEAD /payment` collection behaviour | High |
| OQ-21 | Hash canonicalisation, salt, and encoding | High |
| OQ-28 | Whether rejected attempts are persisted | High |

## API contract and HTTP semantics

| ID | Question | Source | Impact | Proposed resolution | Decision needed |
| --- | --- | --- | --- | --- | --- |
| OQ-01 | Where is the idempotency key supplied, and what is it called? The draft says it is "provided with the payment request as requirement" but does not name a header or body field. | DRAFT `storage.md` "Contents"; DRAFT `api.md` "Making Payments" | Blocking | Require an `Idempotency-Key` request header with the value treated as opaque. Do not accept a body field. | Confirm header vs body field; confirm exact header name. |
| OQ-02 | What characters and minimum length are valid for the key? The draft says "random string of up to 32 characters" but does not define a minimum, character set, or case behaviour. | DRAFT `storage.md` "Contents" | Medium | Require 1-64 characters; no trimming, normalisation, or case folding; any printable string is accepted. | Confirm minimum length, character set, and case sensitivity. |
| OQ-03 | What HTTP status represents "throw conflict error" for a key/hash mismatch? | DRAFT `storage.md` "Contents" | High | `409 Conflict` with `IDEMPOTENCY_KEY_CONFLICT`. | Confirm 409 vs another 4xx. |
| OQ-04 | What status does a successful `POST /payment` return, and what does an idempotent replay return? The draft only specifies 200 for retrieval. | DRAFT `api.md` "Making Payments", "Looking up Payments" | Blocking | New final payment: `201 Created`. Final replay: `201 Created`. No `202 Accepted` in the final synchronous flow. | Confirm 201/201, or choose 200 for both. |
| OQ-05 | What are the JSON field names and types for gateway requests and responses? The challenge uses human-readable names; the skeleton mixes snake_case annotations with camelCase serialization, and has no full-card request field. | CHALLENGE "Processing a payment", "Retrieving a payment's details"; DRAFT `api.md`; CONTEXT `src/**` | Blocking | Request: `card_number` (string), `expiry_month` (integer), `expiry_year` (integer), `currency` (string), `amount` (integer), `cvv` (string). Response: `id` (string UUID), `status` (string enum), `last_four_card_digits` (string), `expiry_month` (integer), `expiry_year` (integer), `currency` (string), `amount` (integer). | Confirm names, snake_case, and the suffix-as-string choice. |
| OQ-06 | Which ISO 4217 currency codes are supported, and is matching case-sensitive? The challenge requires validation against no more than three codes but does not choose them. | CHALLENGE "Processing a payment" currency row | Blocking | Support exactly `GBP`, `USD`, `EUR`, uppercase, case-sensitive. | Choose the three codes and decide whether lowercase input is rejected or normalised. |
| OQ-09 | Are zero, negative, or very large amounts valid? The challenge requires only an integer in minor units and gives no minimum or maximum. | CHALLENGE "Processing a payment" amount row | High | Accept any integer for the initial scope; do not add a positivity rule that the source does not state. Record if a positive-amount business rule is desired. | Confirm whether `amount <= 0` is accepted or rejected, and whether a maximum applies. |
| OQ-10 | Should expiry components and CVV be JSON numbers or strings? The challenge table does not prescribe JSON types. | CHALLENGE "Processing a payment" | Medium | Expiry month/year are integers; CVV is a string to preserve leading zeros; card number is a string. | Confirm types; note that a numeric CVV loses leading zeros. |
| OQ-11 | What should `GET /payment/{id}` return while the payment is still pending? The challenge response table names only `Authorized` and `Declined`, but the draft persists a null status for pending payments. | CHALLENGE "Retrieving a payment's details" table; DRAFT `storage.md` "Contents"; DRAFT `api.md` "Making Payments" | Blocking | Return `409 Conflict` with `PAYMENT_IN_PROGRESS` and no payment body. Alternatives are 404, 200 with a null status, or 202. | Confirm the pending-retrieval contract; if not 409, update `api.md` and `testing.md`. |
| OQ-13 | Is OpenAPI/Swagger documentation part of the deliverable? The repository README mentions Swagger UI at `http://localhost:8090/swagger-ui/index.html`, but the draft does not require it, and the challenge only asks for design documentation. | CONTEXT `README.md`; CHALLENGE "Documentation"; DRAFT is silent | Low | Keep any existing OpenAPI output consistent with this specification if retained, but do not make Swagger a behavioural requirement. The required documentation is the design/assumption note. | Confirm whether to maintain OpenAPI and Swagger UI. |
| OQ-17 | Does a 404 for an unknown route or payment carry a JSON error body, or the framework's default body? The draft says "standard 404 Not Found". | DRAFT `api.md` "API Design", "Looking up Payments"; DRAFT `architecture.md` "Clear communication" | Medium | Return the same JSON error envelope for every non-2xx response, including 404 and 405. | Confirm consistent envelopes vs framework defaults. |
| OQ-18 | Should 405 responses include an `Allow` header? | Not specified; HTTP convention | Low | Include `Allow` listing the supported methods for the route. | Confirm; tests treat it as SHOULD. |
| OQ-19 | The draft says the API exposes "one endpoint over GET and POST", but the only GET lookup is `/payment/{id}`. What should `GET /payment` and `HEAD /payment` do? | DRAFT `api.md` first paragraph vs "Looking up Payments" | High | No collection-listing resource. `GET` and `HEAD /payment` return 405; only `POST /payment` is supported. | Confirm 405 vs 404 for `GET /payment`. |
| OQ-20 | What should `OPTIONS` do? The draft says CORS/`OPTIONS` is not in scope and "should not be accounted for". | DRAFT `api.md` "API Design" | Low | Known routes return 405; unknown routes return 404; no CORS headers. Do not add preflight handling. | Confirm ignoring CORS entirely vs returning a specific status. |
| OQ-29 | How strict is JSON parsing? The sources do not specify unknown fields, duplicate members, missing/wrong `Content-Type`, query parameters, or trailing slashes. | DRAFT `api.md` "API Design"; CHALLENGE | Medium | Parse the body as JSON; ignore unknown fields; do not define query parameters; do not treat a trailing slash as the same route unless the existing router does; do not add a 415 path in this scope. | Confirm strictness, especially unknown-field rejection and `Content-Type` enforcement. |
| OQ-31 | Which timezone decides "current month" for expiry validation? | CHALLENGE "Processing a payment" expiry row; DRAFT is silent | Medium | Use UTC for the expiry boundary and for `requested_at`. | Confirm UTC vs a configured business timezone. |

## Payment validation

| ID | Question | Source | Impact | Proposed resolution | Decision needed |
| --- | --- | --- | --- | --- | --- |
| OQ-07 | Does "expiry must be in the future" accept a card expiring in the current month? Cards are typically valid through the end of the expiry month. | CHALLENGE "Processing a payment" expiry rows | High | Accept the current year/month through the end of the month; reject any earlier month. | Confirm current-month acceptance vs strict "after current month". |
| OQ-08 | Must the expiry year be four digits, and how is it formatted for the bank? The challenge says "value must be in the future"; the simulator example uses `04/2025`. | CHALLENGE "Processing a payment"; CHALLENGE "Calling the simulator" | Medium | Require a four-digit year; reject two-digit years; send `MM/YYYY` with a zero-padded month. | Confirm four-digit input and bank formatting. |
| OQ-30 | Should the card number be Luhn-checked? The challenge requires only 14-19 numeric characters. | CHALLENGE "Processing a payment" card-number row | Medium | Do not add Luhn validation in this scope; enforce the stated length and numeric rules only. | Confirm no Luhn check, or add it as an explicit rule and update tests. |

## Idempotency

| ID | Question | Source | Impact | Proposed resolution | Decision needed |
| --- | --- | --- | --- | --- | --- |
| OQ-14 | What does a replay return when the original payment is still pending (no bank result yet)? The draft says skip the bank and return the previous result, but a pending row has no result. This includes both an in-flight call and a row left pending by a bank failure. | DRAFT `storage.md` "Contents"; DRAFT `api.md` "Making Payments" | Blocking | Return `409 Conflict` with `PAYMENT_IN_PROGRESS` for any pending row; do not call the bank again. A merchant that wants to retry after a failure uses a new idempotency key. This can duplicate a charge if the bank actually processed the payment but the response was lost; reconciliation is out of scope (OQ-26). | Confirm 409 vs waiting, 202, or a null-status 200; confirm whether a bank-failure pending row should instead be retryable with the same key. |
| OQ-22 | Is the idempotency key scoped per merchant or global? Merchant authentication is out of scope. | DRAFT `api.md` auth note; DRAFT `storage.md` | Medium | Global scope: one key maps to one payment across all callers. | Confirm global scope; if merchant identity is added later, revisit. |
| OQ-25 | How are concurrent identical requests serialised? The draft requires no duplicate payment but does not prescribe a race strategy. | DRAFT `architecture.md` "Idempotency"; DRAFT `storage.md` | High | Unique constraint on `idempotency_key`; atomic insert; the loser re-reads and replays or returns an in-progress conflict. | Confirm the unique-constraint strategy and acceptable loser response. |
| OQ-26 | What happens to a payment if the process crashes after the bank call but before the status update? | Sources silent | Medium | Leave the row pending; no automatic reconciliation; record for inspection. | Confirm no reconciliation in scope, or define a recovery job. |

## Bank integration

| ID | Question | Source | Impact | Proposed resolution | Decision needed |
| --- | --- | --- | --- | --- | --- |
| OQ-12 | How should the gateway map bank 503, timeouts, bank 400, and malformed responses? What timeout and retry policy applies? The challenge defines the simulator outcomes but not the gateway's response. | CHALLENGE "Bank simulator"; DRAFT `architecture.md` "Clear communication" | Blocking | 503/transport failure → `503 BANK_UNAVAILABLE`; unexpected/malformed/400 → `502 BANK_ERROR`; leave pending; no automatic retry; use a finite configured timeout (the skeleton suggests 10 s). | Confirm codes, timeout, and no-retry policy. Also confirm whether a payment left pending by a bank failure may be retried later (see OQ-14). |
| OQ-15 | Must the bank `authorization_code` be stored or returned? The bank returns it, but the gateway response table and draft storage field list omit it. | CHALLENGE "Bank simulator", response table; DRAFT `storage.md` "Contents" | Medium | Do not expose it in gateway responses and do not store it. | Confirm discard vs internal storage. |
| OQ-28 | Are invalid/rejected attempts persisted? The draft storage introduction says "ongoing, completed, and rejected payment attempts"; the draft API says validation failure registers nothing; the status list has only authorized/declined/null; the challenge defines a Rejected outcome. | DRAFT `storage.md` introduction and "Contents"; DRAFT `api.md` "Making Payments"; CHALLENGE "Requirements" | High | Treat `Rejected` as the 400 validation outcome, not a stored status. Persist no row and do not call the bank on validation failure. | Confirm the contradiction resolution and whether a separate rejected-attempt audit log is ever required. |

## Error reporting

| ID | Question | Source | Impact | Proposed resolution | Decision needed |
| --- | --- | --- | --- | --- | --- |
| OQ-16 | What is the error envelope shape and the error-code vocabulary? The draft requires a plain-English description and an easily identifiable code but does not name fields or codes. | DRAFT `architecture.md` "Clear communication"; DRAFT `api.md` "Making Payments" | Blocking | Envelope `{error, message, details[]}` with the code table in `api.md` (`VALIDATION_ERROR`, `INVALID_REQUEST_BODY`, `INVALID_PAYMENT_ID`, `INVALID_IDEMPOTENCY_KEY`, `IDEMPOTENCY_KEY_CONFLICT`, `PAYMENT_IN_PROGRESS`, `PAYMENT_NOT_FOUND`, `NOT_FOUND`, `METHOD_NOT_ALLOWED`, `BANK_UNAVAILABLE`, `BANK_ERROR`, `INTERNAL_ERROR`). | Confirm field names and the full code list. |
| OQ-32 | How is "no sensitive data in logs" enforced? The draft states the security principle but not a logging policy. | DRAFT `architecture.md` "Data security"; DRAFT `storage.md` "Hashing" | High | Never log PAN/CVV; disable request-body access logging for `POST /payment`; safe `toString()`; error `details` name rules, not values; log only ID, suffix, status, and hash where useful. | Confirm logging policy and retention of logs. |

## Storage and hashing

| ID | Question | Source | Impact | Proposed resolution | Decision needed |
| --- | --- | --- | --- | --- | --- |
| OQ-21 | What is the exact hash canonicalisation, salt value/placement, and stored encoding? The draft lists components and says they are concatenated with a fixed salt, but gives no delimiter, order details, or encoding. | DRAFT `storage.md` "Hashing" | High | `salt|card_number|MM/YYYY|cvv|currency|amount` → SHA-256 → 64 lowercase hex characters; salt is a fixed configured string, not stored in the DB. | Confirm delimiter, order, salt placement/value management, and hex encoding. |
| OQ-23 | What is the SQLite file path, timestamp format, and schema-change approach? The draft chooses SQLite but gives no operational details. | DRAFT `storage.md` introduction | Medium | Configurable local file (proposed `payments.db`); ISO-8601 UTC `requested_at`; idempotent DDL at startup; no migration framework. | Confirm path, timestamp format, and startup-failure behaviour. |
| OQ-24 | How long are payments retained, and is archival separate from the live table? The draft says "for archival and inspection" but gives no duration. | DRAFT `storage.md` introduction | Medium | Retain indefinitely for the challenge; no deletion endpoint or purge job; `requested_at` indexed for inspection. | Confirm retention policy; archive design is out of scope unless required. |
| OQ-27 | Does `/health` need any IETF fields beyond `status`? The draft references the IETF draft but scopes the initial response to `status: pass`. | DRAFT `api.md` "Health check" | Low | Return only `{"status":"pass"}`; do not add `version`, `releaseId`, `serviceId`, or checks. | Confirm the minimal health contract. |

## Documentation, skeleton, and sources

| ID | Question | Source | Impact | Proposed resolution | Decision needed |
| --- | --- | --- | --- | --- | --- |
| OQ-33 | The skeleton differs from the draft and this specification: it exposes `GET /payment/{id}` (singular), has no `POST /payment`, uses an in-memory `HashMap`, its `PostPaymentRequest` has only `card_number_last_four`, and its `toString()` prints the CVV. How should the skeleton be reconciled? | CONTEXT `src/**`, `src/test/**`; DRAFT `api.md`, `storage.md` | High implementation | Treat the skeleton as a placeholder. Replace `GET /payment/{id}` with `GET /payment/{id}`, add `POST /payment`, replace the in-memory repository with SQLite, add the full card number as transient input only, remove CVV from `toString()`, and align JSON names with OQ-05. | Acknowledge the replacement; confirm no skeleton behaviour is to be preserved except the build setup. |
| OQ-34 | The challenge references an ISO 4217 list and an IETF health-check draft, but those pages were not fetched by instruction. Are the recorded constraints sufficient? | CHALLENGE currency row; DRAFT `api.md` "Health check" | Low | Use the recorded constraints: at most three currency codes, uppercase three-character codes; health-only `status: pass`. Do not fetch or implement the external references. | Confirm no further external reference material is required. |

## Incomplete or silent source sections

These are source gaps, not necessarily separate decisions. They are covered by the items above.

| Gap | Source | Covered by |
| --- | --- | --- |
| No gateway request/response field names or JSON types | CHALLENGE tables are human-readable; DRAFT `api.md` is silent | OQ-05, OQ-10 |
| No POST success status | DRAFT `api.md` only specifies 200 for retrieval | OQ-04 |
| No conflict status | DRAFT `storage.md` says "throw conflict error" | OQ-03 |
| No idempotency-key location or format minimum | DRAFT `storage.md` | OQ-01, OQ-02 |
| No pending-payment retrieval contract | DRAFT stores null status; CHALLENGE only names final statuses | OQ-11 |
| No bank-failure mapping or timeout/retry policy | DRAFT gives a principle only; CHALLENGE defines simulator outcomes | OQ-12 |
| No exact hash canonicalisation or salt value | DRAFT `storage.md` "Hashing" | OQ-21 |
| No SQLite DDL, file path, or timestamp format | DRAFT `storage.md` gives fields only | OQ-23 |
| No retention duration | DRAFT says archival/inspection | OQ-24 |
| No error envelope names or codes | DRAFT `architecture.md` gives a principle only | OQ-16 |
| No 404/405 body or `Allow` header requirement | DRAFT `api.md` says "standard 404" and 405 | OQ-17, OQ-18 |
| No `GET /payment` collection behaviour | DRAFT `api.md` says "one endpoint over GET and POST" | OQ-19 |
| No `OPTIONS` behaviour | DRAFT `api.md` says out of scope | OQ-20 |
| No currency set or case rule | CHALLENGE says at most three ISO codes | OQ-06 |
| No expiry boundary, year format, or timezone | CHALLENGE says "in the future" | OQ-07, OQ-08, OQ-31 |
| No amount minimum/maximum | CHALLENGE says integer | OQ-09 |
| No Luhn requirement | CHALLENGE gives length/numeric rules only | OQ-30 |
| No authorization-code handling | CHALLENGE bank response includes it; gateway response table omits it | OQ-15 |
| No JSON strictness rules | Sources silent | OQ-29 |
| No OpenAPI requirement | Repository README mentions Swagger; challenge asks design documentation | OQ-13 |
| No skeleton reconciliation instruction | `src/**` is a partial placeholder | OQ-33 |

## Contradictions requiring explicit resolution

| Contradiction | Sources | Proposed resolution | Question |
| --- | --- | --- | --- |
| Rejected attempts are stored vs nothing is registered on validation failure | DRAFT `storage.md` introduction vs DRAFT `api.md` "Making Payments" | Validation failures are not persisted; `Rejected` is a 400 outcome, not a stored status. | OQ-28 |
| One endpoint over GET and POST vs only `GET /payment/{id}` | DRAFT `api.md` first paragraph vs "Looking up Payments" | `POST /payment` and `GET /payment/{id}` are the only payment routes; no collection GET. | OQ-19 |
| Draft status list has only authorized/declined/null vs the skeleton enum includes `REJECTED` | DRAFT `storage.md` "Contents"; CONTEXT `PaymentStatus.java` | Do not persist or return `Rejected` as a payment status; use the 400 error response. | OQ-28 |
| Challenge says a successful bank-sent payment response status is `Authorized`/`Declined`; draft says the response lists "authorised or rejected" | CHALLENGE response table; DRAFT `api.md` "Making Payments" | `Rejected` refers only to validation failure before the bank call; bank outcomes are `Authorized`/`Declined`. | OQ-28 |
| Skeleton's `PostPaymentRequest.toString()` includes the CVV; the draft forbids readable card data | CONTEXT `src/**`; DRAFT `architecture.md` "Data security" | Remove CVV (and any PAN) from `toString()` and all logging. | OQ-33, OQ-32 |

## Resolution log

Use this table to record accepted changes. Until a row is filled in, the proposal remains the default.

| ID | Decision | Date | Decided by |
| --- | --- | --- | --- |
| OQ-01 | The key is provided as `Idempotency-Key` HTTP header | — | — |
| OQ-02 | Allow between 1 and 64 characters, allow alphanumeric characters, numbers, dashes, dots, pluses, and both slashes (this should cover majority of things used in identifiers)| — | — |
| OQ-03 | `422 Unprocessable Content`, as per [spec for the header on MDN](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Idempotency-Key#server_error_responses) | — | — |
| OQ-04 | Successful payment submission should return 201 Created; idempotent repeat request should also return 201 Created | — | — |
| OQ-05 | Use the field naming from the challenge description; ignore current values in skeleton code | — | — |
| OQ-06 | Use GBP, USD, and EUR; match case insensitive - all | — | — |
| OQ-07 | Allow cards expiring in current month; if they are invalidated before end of month, the bank will decline the transaction | — | — |
| OQ-08 | Expiry year must be defined as four digits | — | — |
| OQ-09 | Zero and negative values are disallowed; assume high limit of 100 million (in minor units, so 1 million in currency); retail audience won't deal more than that from a card | — | — |
| OQ-10 | Expiry components should be numbers, CVV should be a string (to ensure we preserve any combination of zeroes - keeping as number means that "008" and "0008" would be the same) | — | — |
| OQ-11 | Retrieval of a pending payment returns 409 Conflict with `PAYMENT_IN_PROGRESS`; the same code covers a repeat request whose original payment is still pending | — | — |
| OQ-12 | Pending | — | — |
| OQ-13 | Swagger UI is not a deliverable; OpenAPI documentation of the service is a SHOULD, not a MUST | — | — |
| OQ-14 | Pending | — | — |
| OQ-15 | Pending | — | — |
| OQ-16 | Envelope `{error, message, details[]}`; codes as listed in `api.md`; unknown route uses `NOT_FOUND` | — | — |
| OQ-17 | The missing route should reply with JSON, carrying the machine error code of NOT_FOUND, and human-readable error message | — | — |
| OQ-18 | The 405 responses should include informative `Allow` header | — | — |
| OQ-19 | GET and HEAD on `/payment` should return 405 | — | — |
| OQ-20 | OPTIONS should return 405 on known routes; unknown routes can fall back to default 404 | — | — |
| OQ-21 | Pending | — | — |
| OQ-22 | Pending | — | — |
| OQ-23 | Pending | — | — |
| OQ-24 | Pending | — | — |
| OQ-25 | Pending | — | — |
| OQ-26 | Pending | — | — |
| OQ-27 | Pending | — | — |
| OQ-28 | Pending | — | — |
| OQ-29 | Unknown fields are ignored; duplicate members are effectively a malformed JSON, and thus should result in 400 response | — | — |
| OQ-30 | Pending | — | — |
| OQ-31 | Pending | — | — |
| OQ-32 | Pending | — | — |
| OQ-33 | Pending | — | — |
| OQ-34 | Pending | — | — |
