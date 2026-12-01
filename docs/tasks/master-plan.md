# Master Plan — Payment Gateway

Sources: `docs/specs/{api,architecture,storage,requirements,testing}.md`, the E2E harness
`src/test/java/com/checkout/payment/gateway/e2e/E2ETestBase.java`, and `imposters/bank_simulator.ejs`.

Stack: Java 17, Spring Boot 3.1.5 (`spring-boot-starter-web`), Jackson, `spring-boot-starter-jdbc`
plus `org.xerial:sqlite-jdbc`, direct SQL, no ORM. New Gradle dependencies: the JDBC starter and the
SQLite driver; no other libraries are introduced.

Layout is a thin layered Spring app: controllers → orchestrator → (validator, hasher,
idempotency resolver, repository, bank client). Each component is a plain class with a single
responsibility so it can be unit-tested without Spring.

## Decisions that bind the implementation

| # | Decision | Source / note |
| --- | --- | --- |
| 1 | `POST /payment` returns **201** for a new final payment and for a final replay | Confirmed decision; supersedes the OQ-04 resolution-log note "200 OK" |
| 2 | Field names are `snake_case` exactly as `api.md`; card suffix field is `last_four_card_digits` (string) | `api.md`; `E2ETestBase` |
| 3 | Error envelope is `{error, message, details[{field, message}]}`; `details` only on validation | `E2ETestBase.assertError` |
| 4 | `Idempotency-Key`: header, **1–64** chars, `[A-Za-z0-9._+/\-\\]`, no trim/case-fold, global scope | Confirmed decision; FR-029 and `storage.md` DDL |
| 5 | Same key + different hash → **422** `IDEMPOTENCY_KEY_CONFLICT`; same key + same hash + pending → **409** `PAYMENT_IN_PROGRESS` | `api.md`, OQ-03; confirmed |
| 6 | Unknown route → 404 `NOT_FOUND` (not `ROUTE_NOT_FOUND`); unsupported method → 405 `METHOD_NOT_ALLOWED` with `Allow` | OQ-17, OQ-18 |
| 7 | Retrieval of a still-pending payment → **409** `PAYMENT_IN_PROGRESS`; a 200 body therefore always carries a final status | Confirmed decision; replaces the OQ-11 proposal |
| 8 | Currency matched case-insensitively, canonicalised to uppercase by the request model on assignment and used uppercase everywhere (storage, hash, bank, response) | FR-009, OQ-06 |
| 9 | Amount: integer minor units, `0 < amount <= 100_000_000`, no scaling | FR-010, OQ-09 |
| 10 | Expiry: month 1–12, four-digit year, current UTC month accepted, past rejected, year above 2100 rejected (schema guard) | FR-008, OQ-07/08/31 |
| 11 | Invalid idempotency key is reported alone as `INVALID_IDEMPOTENCY_KEY`, before field validation | `api.md` error table; avoids mixing two error codes |
| 12 | JSON parsing: malformed body, duplicate members, or a value that needs scalar coercion (string→int, float→int) → 400 `INVALID_REQUEST_BODY`; unknown fields ignored | FR-052, OQ-29, `testing.md` |
| 13 | Hash: `SHA-256(salt \| card_number \| MM/YYYY \| cvv \| CURRENCY \| amount)` → 64 lowercase hex | OQ-21, `storage.md` |
| 14 | Bank mapping: 200 + `authorized` bool → final; 503 or I/O/timeout → 503 `BANK_UNAVAILABLE`; anything else → 502 `BANK_ERROR`; no retry | FR-034/035/056, OQ-12 |
| 15 | Schema created by `schema.sql` with `CREATE TABLE IF NOT EXISTS`, `spring.sql.init.mode=always`; startup fails if the DB cannot be opened | FR-055 |
| 16 | `BankClient` is an interface bean so unit tests can substitute a stub and E2E failure scenarios can swap it | `testing.md` |
| 17 | Nothing outside `docs/tasks/` is edited by the planning stage; `TeapotController` is deleted by the controller task | OQ-33 |

## Main source tree

```
src/main/java/com/checkout/payment/gateway/
├── PaymentGatewayApplication.java
│     Spring Boot entry point; no logic beyond `@SpringBootApplication`.
├── config/
│   ├── GatewayProperties.java
│   │     `@ConfigurationProperties("gateway")`: hash salt, bank url, connect/read timeouts,
│   │     supported currency set. Exposes typed getters used by hasher, bank client, validator.
│   ├── JacksonConfiguration.java
│   │     Primary `ObjectMapper`: snake_case naming, unknown properties ignored, scalar coercion
│   │     disabled, duplicate-member detection on, default null handling.
│   └── ClockConfiguration.java
│       `Clock` bean pinned to UTC; injected into validator and service so expiry tests are fixed.
├── controller/
│   ├── PaymentController.java
│   │     `POST /payment`, `GET /payment/{id}` (HEAD handled by Spring's implicit mapping).
│   │     Reads the `Idempotency-Key` header, delegates to `PaymentService`, returns
│   │     `ResponseEntity` with 201/200/400/404/409/422/502/503; never serialises card data.
│   └── HealthController.java
│       `GET /health` → `{"status":"pass"}` with `Content-Type: application/json+health`;
│       other methods fall through to the 405 handler.
├── model/
│   ├── PaymentRequest.java
│   │     Inbound body: `card_number`, `expiry_month`, `expiry_year`, `currency`, `amount`, `cvv`
│   │     as `String`/`Integer` fields. The currency setter uppercases on assignment; a
│   │     `getCardSuffix()` derives the last four digits. Custom `toString()` that never prints
│   │     PAN or CVV.
│   ├── PaymentResponse.java
│   │     Outbound body: `id`, `status`, `last_four_card_digits`, `expiry_month`, `expiry_year`,
│   │     `currency`, `amount`; static factory from a `PaymentRecord`. Only built for final
│   │     payments, so `status` is never null here.
│   ├── PaymentRecord.java
│   │     Repository-facing row: UUID, key, hash, requestedAt, nullable `PaymentStatus`, suffix,
│   │     expiry, currency, amount. No card-data fields exist by construction.
│   ├── PaymentStatus.java
│   │     Enum `Authorized`, `Declined` with exact casing; `null`/absent means pending.
│   ├── BankPaymentRequest.java
│   │     Outbound bank body: `card_number`, `expiry_date` (`MM/YYYY`), `currency`, `amount`, `cvv`.
│   ├── BankPaymentResponse.java
│   │     Inbound bank body: nullable `Boolean authorized`, `authorization_code` (never stored).
│   └── ErrorResponse.java / ErrorDetail.java
│         Error envelope and `{field, message}` detail entry used by every non-2xx response.
├── validator/
│   └── PaymentRequestValidator.java
│       Aggregates all field errors (FR-057) against `PaymentRequest` and the configured clock /
│       currency set, throwing one `ApiException` with the details; validates the idempotency key
│       separately. Mutates nothing — the model already holds the uppercase currency and derives the
│       card suffix. Contains no persistence or HTTP logic.
├── hashing/
│   └── RequestHasher.java
│       Builds the canonical string and SHA-256 hex digest; salted from `GatewayProperties`;
│       pure function, no logging of inputs.
├── repository/
│   ├── PaymentRepository.java
│   │     Interface: `insertPending`, `findById`, `findByIdempotencyKey`, `updateStatus`.
│   ├── JdbcPaymentRepository.java
│   │     Direct SQL over `JdbcTemplate` with bound parameters; UUID↔16-byte BLOB conversion;
│   │     `INSERT` returns duplicate-key failure as `DuplicateIdempotencyKeyException`;
│   │     `UPDATE ... WHERE status IS NULL` reports updated-row count.
│   └── DuplicateIdempotencyKeyException.java
│         Unchecked marker for a unique-constraint violation on `idempotency_key`.
├── bank/
│   ├── BankClient.java
│   │     Interface `BankResult send(BankPaymentRequest)` — the E2E substitution point.
│   ├── HttpBankClient.java
│   │     `RestTemplate` POST to `gateway.bank.url` with configured timeouts, lenient response
│   │     parsing, and classification (authorised / declined / unavailable / error). No retry.
│   └── BankResult.java
│         Small result type: `AUTHORIZED`, `DECLINED`, `UNAVAILABLE`, `ERROR` plus optional code.
├── service/
│   ├── PaymentService.java
│   │     Orchestrator: validate → hash → idempotency resolve → insert pending → bank call →
│   │     conditional status update → build response. Maps bank outcomes to exceptions.
│   ├── IdempotencyResolver.java
│   │     Decision table only: given an existing `PaymentRecord` and a new hash, decide NEW /
│   │     REPLAY / CONFLICT / IN_PROGRESS. Pure, no I/O; keeps the race logic testable.
│   └── PaymentCreationResult.java
│         Value returned to the controller: `PaymentResponse` + whether it was a replay.
└── exception/
    ├── ErrorCode.java
    │     Enum of the stable codes with their HTTP status: `VALIDATION_ERROR`, `INVALID_REQUEST_BODY`,
    │     `INVALID_PAYMENT_ID`, `INVALID_IDEMPOTENCY_KEY`, `IDEMPOTENCY_KEY_CONFLICT`,
    │     `PAYMENT_IN_PROGRESS`, `PAYMENT_NOT_FOUND`, `NOT_FOUND`, `METHOD_NOT_ALLOWED`,
    │     `BANK_UNAVAILABLE`, `BANK_ERROR`, `INTERNAL_ERROR`.
    ├── ApiException.java
    │     Unchecked exception carrying an `ErrorCode`, optional safe message, optional details;
    │     thrown by validator, service and controllers.
    └── CommonExceptionHandler.java
          `@RestControllerAdvice` mapping `ApiException`, `HttpMessageNotReadableException`,
          `HttpRequestMethodNotSupportedException` (sets `Allow`), `NoHandlerFoundException`,
          and generic `Exception` → `ErrorResponse` with `Content-Type: application/json`.
          Never echoes request values or stack traces.

src/main/resources/
├── application.properties
│     port 8090; `spring.mvc.throw-exception-if-no-handler-found=true`;
│     `spring.web.resources.add-mappings=false`; SQLite datasource URL; init mode always;
│     single-connection pool and busy timeout; `gateway.*` settings (salt, bank url, timeouts).
└── schema.sql
      `CREATE TABLE IF NOT EXISTS payments (...)` exactly as `storage.md` DDL
      (`idempotency_key` check 1–64, `request_hash` 64, `status` nullable with the two-value
      check), plus an index on `requested_at`.
```

## Test tree

E2E files are produced from `testing.md` by the separate E2E stage; subagents own only the unit
tests below and must not edit `src/test/java/com/checkout/payment/gateway/e2e/`.

```
src/test/java/com/checkout/payment/gateway/
├── TestCategories.java                    (exists) `Unit` / `E2E` markers.
├── support/TestPayments.java
│     Runtime-generated PAN/CVV helpers (random body + chosen final digit), JSON body builders,
│     and a fixed `Clock`. No literal card numbers in the repository.
├── support/InMemoryPaymentRepository.java (optional)
│     Hand-written fake repository used by service tests to assert call counts and state.
├── validator/PaymentRequestValidatorTest.java
│     Per-field rules: missing, lengths, digits, expiry boundaries with fixed
│     clock, currency casing, amount bounds, CVV, duplicate/multiple errors in one result,
│     and assertions that messages never echo submitted values.
├── hashing/RequestHasherTest.java
│     Determinism, sensitivity to every component, 64 lowercase hex, input-order independence.
├── service/IdempotencyResolverTest.java
│     Full decision table: NEW, REPLAY (final row), CONFLICT (hash differs), IN_PROGRESS (pending).
├── service/PaymentServiceTest.java
│     Orchestration with fake repository and fake bank client: pending row inserted before the
│     bank call, status updated before returning, replay makes zero bank calls, conflict and
│     in-progress throw the right `ApiException`, retrieval of a pending row throws
│     `PAYMENT_IN_PROGRESS`, bank unavailable/error leave the row pending, duplicate-key insert
│     race re-reads and resolves.
├── bank/HttpBankClientTest.java
│     Stub HTTP server or mocked `RestTemplate`: 200 true/false, 503, 400, malformed
│     body, missing `authorized`, timeout → classification; request body shape and `MM/YYYY`.
├── repository/JdbcPaymentRepositoryTest.java
│     Temp-file SQLite: insert pending row, find by id and key, status update guarded by
│     `status IS NULL`, duplicate key rejected, UUID stored as 16 bytes, no card columns,
│     timestamp stable across the update.
├── config/SchemaInitialisationTest.java
│     DDL executed twice on one database succeeds and preserves rows (FR-055).
├── exception/CommonExceptionHandlerTest.java
│     Standalone MockMvc: envelope shape for `ApiException`, unmappable body, 405 with `Allow`,
│     404 unknown route, generic failure → `INTERNAL_ERROR` with no internal detail.
└── controller/
    ├── PaymentControllerTest.java
    │     MockMvc slice over controller + service stubs: header extraction, 201 on create and
    │     replay, 200 on retrieval, `Idempotency-Key` passed through unchanged, JSON contract.
    └── HealthControllerTest.java
          `GET /health` 200 with `{"status":"pass"}` and `application/json+health`; `HEAD` empty;
          `POST /health` → 405 via the advice.
```

## Build and E2E notes

- `build.gradle`: add `spring-boot-starter-jdbc` and `org.xerial:sqlite-jdbc`; keep the existing
  test dependencies. `./gradlew assemble` and `./gradlew test` must pass on JDK 17.
- The E2E test suite should make use of the mock bank simulator; `podman compose up -d` (or `docker` if podman is not available) should be used to initialise the mock, and the tests should proceed once the HTTP request to `http://localhost:8080` resolves (indicating the mock is up); the teardown of the mock should be done with `podman compose down` (or `docker` if podman is not available), and should wait until `podman/docker container list -a` has no container named `bank_simulator`
- The E2E suite runs the real Spring context against a randomly assigned port and against the mock bank handled by podman/docker; the datasource URL stays property-driven (`spring.datasource.url`) so a test can
  point it at a temporary file. Unit tests that need storage create their own temp-file database
  (`jdbc:sqlite::memory:` is per-connection and is not used).
- `application.properties` keeps `server.port=8090` for local runs; E2E uses `RANDOM_PORT`.

## Proposed subagent split

| Task | Scope | Unit tests owned |
| --- | --- | --- |
| T1 Foundation | Gradle deps, `application.properties`, `schema.sql`, application class, `config/*`, `model/*` | `support/TestPayments`, `config/SchemaInitialisationTest` |
| T2 Error contract | `exception/*` (`ErrorCode`, `ApiException`, handler), `model/ErrorResponse`, `model/ErrorDetail` | `exception/CommonExceptionHandlerTest` |
| T3 Request rules | `validator/*`, `hashing/*` | `validator/PaymentRequestValidatorTest`, `hashing/RequestHasherTest` |
| T4 Persistence | `repository/*` | `repository/JdbcPaymentRepositoryTest`, `support/InMemoryPaymentRepository` |
| T5 Bank client | `bank/*` | `bank/HttpBankClientTest` |
| T6 Orchestration | `service/*` | `service/IdempotencyResolverTest`, `service/PaymentServiceTest` |
| T7 HTTP routes | `controller/*` (delete `TeapotController`), route/method wiring | `controller/PaymentControllerTest`, `controller/HealthControllerTest` |

## Spec updates applied

The four confirmed decisions contradicted the spec text, so the following edits were made before the
E2E stage. The E2E tests are generated from `testing.md`, so these had to be corrected first.

| Location | Change |
| --- | --- |
| `open-questions.md` OQ-04, `api.md` scenarios, `testing.md` local flow, `architecture.md` decision table | `POST /payment` success and replay both return 201 |
| `open-questions.md` OQ-02/OQ-16, `api.md` header table and key section, `testing.md` key cases, `architecture.md` validation order, `docs/specs/README.md` glossary and D-05 | idempotency key limit is 1-64 characters |
| `api.md` retrieval section and error table, `testing.md` retrieval table, `architecture.md` retrieval flow, `storage.md` pending/final table, `docs/specs/README.md` A-09 | pending retrieval returns 409 `PAYMENT_IN_PROGRESS` |
| `testing.md` idempotency unit table, error table and local flow, `architecture.md` decision table and error model, `docs/specs/README.md` A-07/A-08 | key/hash mismatch returns 422 `IDEMPOTENCY_KEY_CONFLICT` |
| `api.md` error vocabulary, `architecture.md` error model, `testing.md` routing table, `open-questions.md` OQ-16, `docs/specs/README.md` A-10 | envelope field is `error`; unknown route code is `NOT_FOUND` |
| `testing.md` response inspection row, `open-questions.md` OQ-05 | card suffix field is `last_four_card_digits` |

No requirement changed: FR-001, FR-029, FR-030, FR-031 and the `storage.md` DDL already matched.
