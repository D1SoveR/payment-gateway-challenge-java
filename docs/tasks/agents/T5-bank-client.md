# T5 — Bank client: request, timeout, classification

## Goal

One outbound `POST` to the simulator per payment attempt, bounded by timeouts, classified into four
outcomes. No retry, no odd/even/zero card logic — the simulator decides.

## Files

### `bank/BankResult.java`
`record BankResult(Kind kind, String authorizationCode)` with
`enum Kind { AUTHORIZED, DECLINED, UNAVAILABLE, ERROR }` and static factories
`authorized(code)`, `declined()`, `unavailable()`, `error()`. `authorizationCode` is never logged,
stored, or returned upwards beyond this object.

### `bank/BankClient.java`
```java
public interface BankClient { BankResult send(BankPaymentRequest request); }
```
An interface so tests and the E2E failure scenarios can substitute a stub.

### `bank/HttpBankClient.java`
`@Component` implementing `BankClient`, constructor takes `GatewayProperties`.

- Build one `RestTemplate` with `SimpleClientHttpRequestFactory`, connect and read timeouts taken
  from `gateway.bank.*Timeout` (milliseconds). Use a **local, lenient** `ObjectMapper`
  (`FAIL_ON_UNKNOWN_PROPERTIES` disabled) registered in a `MappingJackson2HttpMessageConverter` —
  the application mapper from T1 is strict and must not be used for the bank payload.
- Send `POST ${gateway.bank.url}` with `Content-Type: application/json` and the five fields
  (`card_number`, `expiry_date`, `currency`, `amount`, `cvv`).
- Classification:

| Observation | Result |
| --- | --- |
| 200 with `authorized == true` | `AUTHORIZED` (carry the code) |
| 200 with `authorized == false` | `DECLINED` |
| 200 with missing/null `authorized` or unparseable body | `ERROR` |
| 503 | `UNAVAILABLE` |
| other 4xx/5xx | `ERROR` |
| connect/read timeout, connection refused, any I/O failure | `UNAVAILABLE` |
| any other `RestClientException` | `ERROR` |

- One attempt only. Log at most the outcome kind; never the request body or the authorization code.

## Tests — `bank/HttpBankClientTest.java`

Use the JDK's `com.sun.net.httpserver.HttpServer` bound to port 0 as a stub (no new dependency, no
real simulator). Point `GatewayProperties.bank.url` at it. Cover:

- 200 `{"authorized":true,"authorization_code":"..."}` → `AUTHORIZED`, code carried.
- 200 `{"authorized":false,"authorization_code":""}` → `DECLINED`.
- 200 `{"authorized":null}`, `{}`, empty body, non-JSON body → `ERROR`.
- 503 → `UNAVAILABLE`; 400 → `ERROR`; 500 → `ERROR`.
- shutdown stub then call → `UNAVAILABLE` (connection refused).
- handler sleeping longer than a short configured read timeout (for example 200 ms) →
  `UNAVAILABLE`, and the call still returns (no hang).
- captured request: method `POST`, path from the configured URL, exactly five body fields, and
  `expiry_date` formatted `MM/YYYY` (for example `04/2027`) from the supplied
  `BankPaymentRequest`.

Assert in every test that the request is made exactly once (handler counter), and that no assertion
message prints the card number or CVV.

## Done when

`./gradlew test --tests '*HttpBankClientTest*'` passes in isolation with no simulator running.
