# T1 — Foundation: build, configuration, schema, contract models

## Goal

Make the project build with persistence dependencies and define every shared type the other tasks
compile against. No business logic, no controllers, no SQL access code.

## Files

### `build.gradle`
Add `implementation 'org.springframework.boot:spring-boot-starter-jdbc'` and
`implementation 'org.xerial:sqlite-jdbc:3.44.1.0'`. Keep everything else.

### `.gitignore`
Append `payments.db*` so the local database is never committed.

### `src/main/resources/application.properties`
```
server.port=8090
spring.datasource.url=jdbc:sqlite:payments.db
spring.datasource.driver-class-name=org.sqlite.JDBC
spring.datasource.hikari.maximum-pool-size=1
spring.sql.init.mode=always
spring.mvc.throw-exception-if-no-handler-found=true
spring.mvc.dispatch-options-request=true
spring.web.resources.add-mappings=false
gateway.hash-salt=<fixed local salt string>
gateway.currencies=GBP,USD,EUR
gateway.bank.url=http://localhost:8080/payments
gateway.bank.connect-timeout=2s
gateway.bank.read-timeout=5s
```
The first three `spring.mvc`/`spring.web` lines are required so an unknown route raises
`NoHandlerFoundException` (404 envelope) and `OPTIONS` on a known route reaches the handler mapping
(405) instead of the servlet container's default 200.

### `src/main/resources/schema.sql`
Copy the DDL from `docs/specs/storage.md` verbatim (`CREATE TABLE IF NOT EXISTS payments (...)`,
`idempotency_key` UNIQUE with a 1–64 length check, `request_hash` length 64, nullable `status` with
the two-value check, `expiry_year` 2026–2100). Add
`CREATE INDEX IF NOT EXISTS idx_payments_requested_at ON payments(requested_at);`.
No PAN, CVV, or authorization-code column.

### `PaymentGatewayApplication.java`
Add `@ConfigurationPropertiesScan` next to `@SpringBootApplication`.

### `config/GatewayProperties.java`
`@ConfigurationProperties(prefix = "gateway")`, plain class with getters/setters:
`String hashSalt`, `List<String> currencies`, nested `Bank bank` (`String url`,
`Duration connectTimeout`, `Duration readTimeout`). Defaults: currencies `GBP,USD,EUR`,
timeouts `2s`/`5s`.

### `config/JacksonConfiguration.java`
`@Bean @Primary ObjectMapper`:
`PropertyNamingStrategies.SNAKE_CASE`; disable `FAIL_ON_UNKNOWN_PROPERTIES`; disable
`MapperFeature.ALLOW_COERCION_OF_SCALARS` and `DeserializationFeature.ACCEPT_FLOAT_AS_INT` (so
`"100"` or `10.5` for an integer field fails); enable
`JsonParser.Feature.STRICT_DUPLICATE_DETECTION` on the factory. Leave null inclusion at default —
`ErrorResponse` decides its own null handling in T2.

### `config/ClockConfiguration.java`
`@Bean Clock clock()` returning `Clock.systemUTC()`.

### `model/PaymentRequest.java`
Mutable POJO: `String cardNumber`, `Integer expiryMonth`, `Integer expiryYear`, `String currency`,
`Integer amount`, `String cvv` with getters/setters (Jackson must see nulls for missing fields).
`setCurrency` uppercases its argument with `Locale.ROOT` on assignment, so the instance always holds
the canonical code; null stays null. Add `getCardSuffix()` returning the last four characters of
`cardNumber`, or `null` when `cardNumber` is null or shorter than four characters — it is a pure
derivation used after validation and never throws. Override `toString()` to print only
`expiryMonth`, `expiryYear`, `currency`, `amount` — never the card number or CVV.

### `model/PaymentStatus.java`
`enum PaymentStatus { Authorized, Declined }` — the constant names are the exact API and database
values. Add `static PaymentStatus fromStored(String value)` returning `null` for `null`.

### `model/PaymentRecord.java`
`record PaymentRecord(UUID id, String idempotencyKey, String requestHash, Instant requestedAt,
PaymentStatus status, String cardSuffix, int expiryMonth, int expiryYear, String currency,
int amount)` plus `boolean isPending()` (`status == null`).

### `model/PaymentResponse.java`
`record PaymentResponse(UUID id, PaymentStatus status, String lastFourCardDigits, int expiryMonth,
int expiryYear, String currency, int amount)`. Snake_case naming turns `lastFourCardDigits` into
`last_four_card_digits` and `UUID` serialises as the canonical string. Add
`static PaymentResponse from(PaymentRecord record)`; it is only called for final payments.

### `model/BankPaymentRequest.java`
`record BankPaymentRequest(String cardNumber, String expiryDate, String currency, int amount,
String cvv)`. Override `toString()` — a record's default `toString()` would print the PAN and CVV.

### `model/BankPaymentResponse.java`
`record BankPaymentResponse(Boolean authorized, String authorizationCode)` with
`@JsonIgnoreProperties(ignoreUnknown = true)` and a `toString()` that omits both values.

## Tests

### `src/test/java/com/checkout/payment/gateway/support/TestPayments.java`
Shared helpers: `String cardNumberEndingWith(int lastDigit)` (15 random digits + the given digit),
`String cvv()` (3–4 random digits), `PaymentRequest validRequest(...)` variants,
`Clock fixedClock()`, `String toJson(Object)`. No literal PANs or CVVs.

### `src/test/java/com/checkout/payment/gateway/config/SchemaInitialisationTest.java`
Plain JDBC against a temp-file SQLite database (`@TempDir`): execute `schema.sql` twice, assert both
runs succeed, a row inserted between runs survives, `PRAGMA table_info(payments)` contains no
`card_number`/`cvv`/`authorization_code` column, and `payment_id` is declared `BLOB`.

## Done when

`./gradlew assemble` succeeds, `SchemaInitialisationTest` passes, and
`grep -ri "cvv" src/main/java/com/checkout/payment/gateway/model` shows it only inside redacted
`toString()` output.
