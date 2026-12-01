# T3 — Request rules: validation and request hashing

## Goal

Validate a `PaymentRequest` and the idempotency key, normalise the currency, derive the card suffix,
and compute the salted request hash. Pure logic, no HTTP and no persistence.

## Files

### `validator/PaymentRequestValidator.java`
`@Component`, constructor takes `GatewayProperties` and `Clock`.

- `void validateIdempotencyKey(String key)` — throws
  `new ApiException(ErrorCode.INVALID_IDEMPOTENCY_KEY)` when the value is `null`, empty, longer than
  64 characters, or not matched by `^[A-Za-z0-9._+/\\-]{1,64}$`. No trim, no case folding.
  It is called **before** field validation, so a bad key yields that code alone.
- `void validate(PaymentRequest request)` — evaluates every field, collects one `ErrorDetail` per
  failing field in the order `card_number`, `expiry_month`, `expiry_year`, `currency`, `amount`,
  `cvv`, then throws `ApiException.validation(details)` if any failed. Nothing is modified: the
  `PaymentRequest` already carries the canonical currency (`setCurrency` uppercases) and derives the
  card suffix (`getCardSuffix()`).

Rules (null → `"is required"`):

| Field | Rule | Message |
| --- | --- | --- |
| `card_number` | `^[0-9]{14,19}$` (ASCII digits only) | `must be 14 to 19 numeric characters` |
| `expiry_month` | 1–12 | `must be between 1 and 12` |
| `expiry_year` | 1000–2100 and `year/month` not before the current UTC year/month | `must be a four-digit year` / `must not be in the past` |
| `currency` | three characters, case-insensitive match against `GatewayProperties.currencies` (compare the stored value, uppercased by the model) | `must be one of GBP, USD, EUR` (build the list from the configured set) |
| `amount` | 1–100,000,000 inclusive | `must be an integer between 1 and 100000000` |
| `cvv` | `^[0-9]{3,4}$` | `must be 3 or 4 numeric characters` |

Type-level failures (`"04"` for a month, `10.5` for an amount) never reach the validator — T1's
Jackson configuration rejects them as `INVALID_REQUEST_BODY`.

### `hashing/RequestHasher.java`
`@Component`, constructor takes `GatewayProperties`. `String hash(PaymentRequest request)`:
canonical form `<salt>|<card_number>|<MM/YYYY>|<cvv>|<CURRENCY>|<amount>` (month zero-padded to two
digits, amount in plain base 10, currency read from the already-canonical field), SHA-256, lowercase
hex via `HexFormat.of()`. 64 characters. No logging of inputs or output.

## Tests

### `validator/PaymentRequestValidatorTest.java`
Fixed clock at a known instant. Cover: each field missing; card 13/14/19/20 characters, letters,
spaces, hyphens, plus sign, Unicode digits; months 0/1/12/13/-1; year two-digit, past month, current
month, future month, year 2101; currencies `GBP`/`gbp`/`Gbp`/`USD`/`EUR`/`US`/`USDD`/`JPY`; amounts
1/1050/100000000/0/-1; CVVs 3-digit, 4-digit with leading zero, 2-digit, 5-digit, non-numeric; a
request with two bad fields produces two details in field order. Assert `INVALID_IDEMPOTENCY_KEY`
for null, `""`, 65 characters, a key with a space, `_`, `@`; assert 1-, 32- and 64-character allowed
keys pass. Assert no `detail.getMessage()` contains the submitted card number or CVV.

Also assert the model contract the validator relies on: `setCurrency("gbp")` leaves `getCurrency()`
returning `GBP`; `validate` leaves `cardNumber`, `cvv` and `amount` unchanged (no normalisation side
effects); `getCardSuffix()` returns the last four digits including a leading zero, `null` when
`cardNumber` is null, and `null` for a value shorter than four characters.

### `hashing/RequestHasherTest.java`
Identical input hashes identically; changing card number, expiry month, expiry year, CVV, currency,
or amount each changes the result; output matches `^[0-9a-f]{64}$`; hashing twice yields the same
value; different `GatewayProperties` salts produce different hashes.

## Done when

`./gradlew test --tests '*PaymentRequestValidatorTest*' --tests '*RequestHasherTest*'` passes and
no assertion failure message prints a full PAN or CVV.
