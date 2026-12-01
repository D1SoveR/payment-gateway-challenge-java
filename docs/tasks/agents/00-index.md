# Implementation Tasks — Index

One file per subagent. Each task owns a small set of classes **and** the unit tests for those
classes. Read `docs/tasks/master-plan.md` first; its "Decisions that bind the implementation" table
is authoritative and overrides any conflicting wording in older spec text.

Execution order and dependencies:

| # | File | Depends on | Can run in parallel with |
| --- | --- | --- | --- |
| T1 | `T1-foundation.md` | — | — |
| T2 | `T2-error-contract.md` | T1 (models) | T4, T5 |
| T3 | `T3-request-rules.md` | T1, T2 | T4, T5 |
| T4 | `T4-persistence.md` | T1 | T2, T3, T5 |
| T5 | `T5-bank-client.md` | T1 | T2, T3, T4 |
| T6 | `T6-orchestration.md` | T2, T3, T4, T5 | — |
| T7 | `T7-http-routes.md` | T2, T6 | — |

## Rules for every task

1. **Stay inside your file list.** Do not edit other packages, `docs/`, `build.gradle` (only T1),
   or anything under `src/test/java/com/checkout/payment/gateway/e2e/`. The E2E suite is generated
   separately and exercises the real bank simulator, so unit tests must never depend on
   `localhost:8080`.
2. **Java 17, Spring Boot 3.1.5.** JDK at `/home/d1sover/.jdks/openjdk-17.0.2`. JUnit 5 + AssertJ
   only; no new dependencies (T1 adds `spring-boot-starter-jdbc` and `org.xerial:sqlite-jdbc`).
3. **Card data.** A full PAN or CVV must never appear in a response, a database column, a log line,
   an exception message, or a `toString()`. Any type that carries them (request models, bank
   request, validated payment) overrides `toString()`. Tests build PANs and CVVs at runtime, never
   as literals.
4. **Unit tests are deterministic.** Inject a fixed `Clock`; use a temp-file SQLite database or a
   fake repository; never hit the network. Assert stable error codes, not prose.
5. **Done means:** `./gradlew assemble` compiles, `./gradlew test` passes, and your new tests fail
   if the behaviour they describe is removed.
6. Keep code small and explicit. No ORM, no queues, no caching, no speculative abstraction.
