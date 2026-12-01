# T7 — HTTP routes: payment and health controllers

## Goal

Expose the two payment routes and the health route with the exact statuses, headers and JSON bodies
the E2E suite expects, and remove the placeholder catch-all controller.

## Files

### `controller/PaymentController.java`
`@RestController`, constructor takes `PaymentService` and `ObjectMapper`.

- `@PostMapping("/payment")`
  `create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
  @RequestBody PaymentRequest request)`
  → `service.create(request, idempotencyKey)` →
  `ResponseEntity.status(201).contentType(MediaType.APPLICATION_JSON).body(result.response())`.
  Always 201 for a final payment, new or replay. `required = false` so a missing header reaches the
  validator and becomes `INVALID_IDEMPOTENCY_KEY` rather than a Spring 400.
- `@RequestMapping(value = "/payment/{id}", method = {GET, HEAD})`
  → parse the path value as a UUID: on `IllegalArgumentException` throw
  `new ApiException(ErrorCode.INVALID_PAYMENT_ID)`; a parsed value whose canonical string differs
  from the supplied value (case-insensitively) is also invalid. → `service.get(uuid)` → 200 with the
  body.
- `HEAD`: serialise the response object with the injected `ObjectMapper`, set `Content-Length` to the
  UTF-8 byte length of that JSON, set `Content-Type: application/json`, and return a `null` body.
  `GET` returns the object and lets Spring serialise it. Never build a body by hand for `GET`.
- No `Location` header, no card data in responses (the DTO already guarantees this).

### `controller/HealthController.java`
`@RestController`. `@RequestMapping(value = "/health", method = {GET, HEAD})` returning
`{"status":"pass"}` with `Content-Type` set from `MediaType.parseMediaType("application/json+health")`.
For `HEAD`, set the same `Content-Type`, set `Content-Length` to the byte length of
`{"status":"pass"}`, and return no body. `POST`/`PUT`/`PATCH`/`DELETE`/`OPTIONS` on `/health` must
fall through to the 405 handler with `Allow: GET, HEAD` — do not add mappings for them.

### Delete `controller/TeapotController.java`
It is the placeholder that answers every route with 418 and would mask 404/405 behaviour.

### Routing expectations the controllers must not break
- `/payment` with `GET`/`HEAD` → 405 `Allow: POST`; with `PUT`/`PATCH`/`DELETE`/`OPTIONS` → 405.
- `/payment/{id}` with `POST`/`PUT`/`PATCH`/`DELETE`/`OPTIONS` → 405 `Allow: GET, HEAD`.
- `/payment/a/b` and any other path → 404 `NOT_FOUND` (relies on the T1 properties and the T2
  handler; add nothing here).
- `HEAD` error responses (`400`/`404`/`409`) carry the JSON content type and an empty body.

## Tests

### `controller/PaymentControllerTest.java`
`@WebMvcTest(PaymentController.class)` with
`@Import({CommonExceptionHandler.class, JacksonConfiguration.class})` and `@MockBean PaymentService`.

- `POST /payment` stub returns a final `PaymentResponse` → 201, JSON content type, exactly the seven
  fields, `status` `Authorized`.
- replay stub (`replay == true`) → still 201 with the same body.
- the odd key `a/b+c.d-e\f0123456789` reaches the service unchanged (capture with `ArgumentCaptor`).
- no `Idempotency-Key` header → service receives `null`.
- `GET /payment/{id}` stub → 200 with the seven fields; uppercase and lowercase canonical UUIDs both
  accepted; `not-a-uuid`, `123`, `1-1-1-1-1` and a hyphen-mangled UUID → 400 `INVALID_PAYMENT_ID`
  with the standard envelope and no `details`.
- `HEAD /payment/{id}` → 200, empty body, `Content-Type: application/json`, and `Content-Length`
  equal to the UTF-8 byte length of the JSON the same `GET` returns.

### `controller/HealthControllerTest.java`
`@WebMvcTest(HealthController.class)` with `@Import(CommonExceptionHandler.class)`.

- `GET /health` → 200, `Content-Type` `application/json+health`, body `{"status":"pass"}` with no
  other fields.
- `HEAD /health` → 200, same content type, empty body, `Content-Length` 17.
- `POST /health` and `OPTIONS /health` → 405 `METHOD_NOT_ALLOWED` with `Allow` containing `GET` and
  `HEAD`, JSON envelope.

## Done when

`./gradlew test --tests '*PaymentControllerTest*' --tests '*HealthControllerTest*'` passes,
`TeapotController` no longer exists, and `./gradlew assemble` is clean.
