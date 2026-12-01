# T6 — Orchestration: idempotency decision and payment service

## Goal

Wire validation, hashing, persistence and the bank call into the two flows, with the idempotency
decision table isolated in its own pure class.

## Files

### `service/IdempotencyResolver.java`
`@Component`, no dependencies. `enum Decision { NEW, REPLAY, CONFLICT, IN_PROGRESS }` and

```java
Decision decide(PaymentRecord existing, String newHash); // existing may be null
```

| Existing | Hash | Status | Decision |
| --- | --- | --- | --- |
| `null` | — | — | `NEW` |
| present | differs | any | `CONFLICT` |
| present | equal | `null` (pending) | `IN_PROGRESS` |
| present | equal | `Authorized`/`Declined` | `REPLAY` |

### `service/PaymentCreationResult.java`
`record PaymentCreationResult(PaymentResponse response, boolean replay)`.

### `service/PaymentService.java`
`@Service`, constructor takes `PaymentRequestValidator`, `RequestHasher`, `PaymentRepository`,
`BankClient`, `Clock`. **Do not annotate with `@Transactional`** — the pending row must be committed
before the bank call, and the status update is a separate write.

`create(PaymentRequest request, String idempotencyKey)`:

1. `validateIdempotencyKey(key)` — before anything else.
2. `validator.validate(request)` — throws a single `ApiException` carrying every field error; it
   mutates nothing.
3. `String hash = hasher.hash(request)`.
4. `Decision decision = resolver.decide(repository.findByIdempotencyKey(key).orElse(null), hash)`.
   - `REPLAY` → return the stored payment as `PaymentCreationResult(response, true)`; no bank call.
   - `CONFLICT` → `ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT)`; no bank call, row untouched.
   - `IN_PROGRESS` → `ApiException(ErrorCode.PAYMENT_IN_PROGRESS)`; no bank call.
5. `NEW`: build `PaymentRecord(UUID.randomUUID(), key, hash, clock.instant(), null,
   request.getCardSuffix(), request.getExpiryMonth(), request.getExpiryYear(),
   request.getCurrency(), request.getAmount())`, `repository.insertPending(record)`.
   On `DuplicateIdempotencyKeyException`: re-read by key and repeat step 4's decision; if the row is
   still absent, throw `ApiException(ErrorCode.INTERNAL_ERROR)`. Never insert twice, never call the
   bank twice.
6. Build `BankPaymentRequest` from the request, with
   `expiryDate = String.format("%02d/%04d", request.getExpiryMonth(), request.getExpiryYear())`,
   then `bankClient.send(...)`.
7. Map the result:
   - `AUTHORIZED` → update to `Authorized`; `DECLINED` → update to `Declined`.
     Then `repository.updateStatus(id, status)`. If it returns `false`, re-read: if the stored row is
     final, answer with that stored status; otherwise throw `ApiException(ErrorCode.INTERNAL_ERROR)`.
     Never fabricate a success.
   - `UNAVAILABLE` → leave pending, throw `ApiException(ErrorCode.BANK_UNAVAILABLE)`.
   - `ERROR` → leave pending, throw `ApiException(ErrorCode.BANK_ERROR)`.
8. Return `PaymentCreationResult(PaymentResponse.from(finalRecord), false)`.

`get(UUID id)`:
`repository.findById(id).orElseThrow(() -> new ApiException(ErrorCode.PAYMENT_NOT_FOUND))`; if
`record.isPending()` throw `new ApiException(ErrorCode.PAYMENT_IN_PROGRESS)`; otherwise
`PaymentResponse.from(record)`.

## Tests

### `service/IdempotencyResolverTest.java`
One test per row of the table, plus: same hash on a `Authorized` and on a `Declined` row both replay;
hash comparison is exact (a hash differing in one character conflicts).

### `service/PaymentServiceTest.java`
Fake repository (`support/InMemoryPaymentRepository` from T4) plus a hand-written recording
`BankClient` stub; fixed `Clock`; real `PaymentRequestValidator`, `RequestHasher` and
`IdempotencyResolver`.

Assert:
- `NEW` + `AUTHORIZED`: one insert, one bank call, final row `Authorized`, result `replay == false`,
  and the repository already held a pending row at the moment the bank was called (have the bank
  stub query the fake repository inside `send`).
- same for `DECLINED`.
- `UNAVAILABLE` / `ERROR`: row stays pending, `BANK_UNAVAILABLE` / `BANK_ERROR` thrown, one bank
  call, no status update.
- `REPLAY`: second identical call inserts nothing, makes zero bank calls, returns the same id and
  body, `replay == true`.
- `CONFLICT` with a changed amount, card, expiry, CVV or currency: `422` code, original row
  unchanged, zero bank calls.
- `IN_PROGRESS` (row seeded as pending with the same hash): `PAYMENT_IN_PROGRESS`, zero bank calls.
- invalid key and invalid field never touch the repository or the bank (assert zero calls) and
  return the matching `ErrorCode`.
- duplicate-key insert race: repository pre-seeded between the lookup and the insert (fake configured
  to throw once) resolves to replay, conflict or in-progress as appropriate, with at most one bank
  call.
- `get` of a final row returns the stored fields; unknown id → `PAYMENT_NOT_FOUND`; pending row →
  `PAYMENT_IN_PROGRESS`.
- `updateStatus` returning `false` with a final stored row answers from storage; with a still-pending
  row returns `INTERNAL_ERROR`.

## Done when

`./gradlew test --tests '*IdempotencyResolverTest*' --tests '*PaymentServiceTest*'` passes; the tests
contain no literal PAN/CVV; the service class contains no SQL and no HTTP code.
