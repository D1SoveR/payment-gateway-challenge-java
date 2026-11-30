# API Specification

This document defines the HTTP contract. Behaviour is normative through the referenced requirement IDs in [`requirements.md`](requirements.md). Names and status codes marked **Proposed** are not stated by the challenge or the draft; they are listed in [`open-questions.md`](open-questions.md).

## Conventions

| Item | Value | Source |
| --- | --- | --- |
| Local base URL | `http://localhost:8090` | Context `application.properties`; FR-028 |
| Data format | JSON (`application/json`, UTF-8) | Draft `api.md`; FR-027 |
| Field naming | `snake_case` | **Proposed** (OQ-05) |
| Authentication | None; every request is treated as authorised | Draft `api.md`; FR-038 |
| Payment ID | Canonical UUID string | Draft `storage.md`; FR-017 |
| Idempotency transport | `Idempotency-Key` request header | **Proposed** (OQ-01) |
| Card data in responses | Last four digits only | Challenge; Draft `architecture.md`; FR-013, FR-039 |
| Card data in errors/logs | Never full PAN or CVV | Draft `architecture.md`; FR-039, FR-041 |

### Headers

| Header | Direction | Required | Constraints | Requirement |
| --- | --- | --- | --- | --- |
| `Content-Type` | Request | SHOULD be `application/json` for bodies | A missing or different content type is not specified; see OQ-29 | FR-027 |
| `Accept` | Request | No | JSON is returned regardless | FR-027 |
| `Idempotency-Key` | Request | Yes for `POST /payment` | Opaque string, 1-32 characters; case-sensitive value; globally scoped | FR-029, FR-053 |
| `Content-Type` | Response | Yes | `application/json` | FR-027 |
| `Allow` | Response | SHOULD on 405 | Lists supported methods for the route | FR-025; **Proposed** (OQ-18) |

The `Idempotency-Key` header name is matched case-insensitively as an HTTP header. Its value is treated as an opaque string and MUST NOT be trimmed, normalised, or case-folded. Empty values are invalid.

## Endpoint summary

| Method | Path | Purpose | Success | Requirements |
| --- | --- | --- | --- | --- |
| `POST` | `/payment` | Create a payment | `201 Created` for a new final payment; `200 OK` for an idempotent replay | FR-001 to FR-015, FR-029 to FR-035 |
| `GET` | `/payment/{id}` | Retrieve a payment | `200 OK` | FR-016 to FR-020 |
| `HEAD` | `/payment/{id}` | Retrieve headers only | Same as `GET`, empty body | FR-026 |
| `GET` | `/health` | Service health | `200 OK` | FR-021 |
| `HEAD` | `/health` | Service health headers | `200 OK`, empty body | FR-022 |

No other routes or methods are supported. See [Method and route matrix](#method-and-route-matrix).

## `POST /payment`

Creates a card payment. The gateway validates the request, checks idempotency, persists a pending payment, calls the acquiring bank, updates the status, and returns the final outcome.

### Request body

| Field | JSON type | Required | Constraints | Notes | Requirement |
| --- | --- | --- | --- | --- | --- |
| `card_number` | string | Yes | 14-19 characters; digits `0-9` only; no spaces or separators | Full PAN. Transient only: never stored, returned, or logged. | FR-005, FR-006, FR-040, FR-041 |
| `expiry_month` | integer | Yes | 1-12 inclusive | Two-digit month is not required; `4` and `04` are the same JSON number. | FR-005, FR-007 |
| `expiry_year` | integer | Yes | Four-digit calendar year; combined month/year must not be in the past | **Proposed** four-digit form (OQ-08); current month accepted (OQ-07). | FR-005, FR-008 |
| `currency` | string | Yes | Exactly 3 characters; uppercase; one of `GBP`, `USD`, `EUR` | **Proposed** set of three ISO 4217 codes (OQ-06). | FR-005, FR-009 |
| `amount` | integer | Yes | Integer minor units; no fraction or decimal point | `1` means 0.01 for a two-decimal currency; zero/negative accepted under the proposed no-extra-rule default (OQ-09). | FR-005, FR-010, FR-049 |
| `cvv` | string | Yes | 3-4 characters; digits `0-9` only | Transient only: never stored, returned, or logged. A JSON string preserves leading zeros. | FR-005, FR-011, FR-040, FR-041 |

Unknown body fields are not specified; see OQ-29. Duplicate JSON members are not specified; see OQ-29.

### Request example

The placeholders below stand for test values. A full PAN or CVV MUST NOT be committed to the repository or written to logs.

```http
POST /payment HTTP/1.1
Host: localhost:8090
Content-Type: application/json
Idempotency-Key: 7c9e6679-7425-40de-944b-e07fc1f90ae7

{
  "card_number": "<14-19 digit PAN>",
  "expiry_month": 4,
  "expiry_year": 2027,
  "currency": "GBP",
  "amount": 100,
  "cvv": "<3-4 digit CVV>"
}
```

### Success response — new payment

Status: **`201 Created`** (Proposed; OQ-04).

| Field | JSON type | Required | Description | Requirement |
| --- | --- | --- | --- | --- |
| `id` | string | Yes | Canonical UUID of the stored payment | FR-012, FR-017, FR-044 |
| `status` | string enum | Yes | `Authorized` or `Declined` | FR-002, FR-003, FR-050 |
| `card_number_last_four` | string | Yes | Exactly the last four digits, preserving leading zeros | FR-012, FR-013 |
| `expiry_month` | integer | Yes | 1-12 | FR-012 |
| `expiry_year` | integer | Yes | Four-digit year | FR-012 |
| `currency` | string | Yes | Three-character code | FR-012 |
| `amount` | integer | Yes | Minor units, unchanged from the request | FR-012, FR-049 |

The response MUST NOT contain `card_number`, `cvv`, `authorization_code`, or any full PAN. `card_number_last_four` is a string because a numeric type would lose leading zeros.

```json
{
  "id": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "status": "Authorized",
  "card_number_last_four": "1234",
  "expiry_month": 4,
  "expiry_year": 2027,
  "currency": "GBP",
  "amount": 100
}
```

A `Location` header is not required by the sources.

### Success response — idempotent replay

Status: **`200 OK`** (Proposed; OQ-04).

If the same `Idempotency-Key` and same request hash are presented after the original payment is final, the gateway returns the original payment body unchanged and does not call the bank. The `id` is the original payment ID. See FR-030.

### Error responses

| Condition | Status | Error code | Requirement |
| --- | --- | --- | --- |
| Missing/empty/over-32-character idempotency key | 400 | `INVALID_IDEMPOTENCY_KEY` | FR-029 |
| One or more invalid fields | 400 | `VALIDATION_ERROR` | FR-004 to FR-011, FR-036, FR-057 |
| Malformed JSON or unmappable field type | 400 | `INVALID_REQUEST_BODY` | FR-052 |
| Same idempotency key, different request hash | 409 | `IDEMPOTENCY_KEY_CONFLICT` | FR-031 |
| Same idempotency key, same hash, original still pending | 409 | `PAYMENT_IN_PROGRESS` | FR-030 |
| Bank returns 503 or is unreachable | 503 | `BANK_UNAVAILABLE` | FR-035 |
| Bank returns malformed or unexpected response | 502 | `BANK_ERROR` | FR-035 |
| Unexpected server failure | 500 | `INTERNAL_ERROR` | FR-036, NFR-003 |

A bank failure leaves the payment pending; it does not fabricate `Declined`. See [Bank integration](#bank-integration).

### Validation error example

```json
{
  "error_code": "VALIDATION_ERROR",
  "message": "The payment request is invalid.",
  "details": [
    {
      "field": "card_number",
      "message": "must be 14 to 19 numeric characters"
    },
    {
      "field": "expiry_month",
      "message": "must be between 1 and 12"
    }
  ]
}
```

`details` MUST NOT echo the submitted card number or CVV. A safe message may name the field and the rule, for example `must be 14 to 19 numeric characters`, but never the value.

### Idempotency conflict example

```json
{
  "error_code": "IDEMPOTENCY_KEY_CONFLICT",
  "message": "The idempotency key has already been used with different payment details.",
  "details": []
}
```

## `GET /payment/{id}`

Retrieves a stored payment by its UUID.

### Path parameter

| Name | Type | Required | Constraints | Requirement |
| --- | --- | --- | --- | --- |
| `id` | string | Yes | Canonical UUID; malformed values are rejected with 400, not 404 | FR-017, FR-018 |

### Success response

Status: **`200 OK`**.

The body is identical in shape to the payment-creation success body:

```json
{
  "id": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "status": "Authorized",
  "card_number_last_four": "1234",
  "expiry_month": 4,
  "expiry_year": 2027,
  "currency": "GBP",
  "amount": 100
}
```

If the payment is still pending, the proposed response is `200 OK` with `"status": null` (OQ-11). The challenge only names `Authorized` and `Declined`; this deviation is flagged.

### Error responses

| Condition | Status | Error code | Requirement |
| --- | --- | --- | --- |
| `id` is not a valid UUID | 400 | `INVALID_PAYMENT_ID` | FR-018 |
| No payment with that UUID | 404 | `PAYMENT_NOT_FOUND` | FR-019 |
| Unexpected server failure | 500 | `INTERNAL_ERROR` | FR-036 |

The draft's wording "standard 404 Not Found" is implemented as a JSON error envelope so that the error-reporting principle applies consistently. See OQ-17.

## `HEAD` behaviour

`HEAD` uses the `GET` path, skips the response content, and retains the status and headers. It is not a separate GET resource.

| Target | `HEAD` behaviour | Requirement |
| --- | --- | --- |
| `/health` | `200 OK`, `Content-Type: application/json`, no body | FR-022, FR-026 |
| `/payment/{id}` existing | `200 OK`, same headers as `GET`, no body | FR-026 |
| `/payment/{id}` malformed UUID | `400`, same headers as `GET`, no body | FR-018, FR-026 |
| `/payment/{id}` unknown UUID | `404`, same headers as `GET`, no body | FR-019, FR-026 |
| `/payment` | `405`, because there is no `GET /payment` collection resource | FR-025, FR-026; OQ-19 |
| Any unsupported route | `404` | FR-024 |

A `HEAD` response SHOULD carry the same `Content-Length` that the corresponding `GET` response would carry, even though no body is sent. This follows the draft's instruction to retain all headers.

## `GET /health`

Returns a fixed health response.

Status: **`200 OK`**.

```json
{
  "status": "pass"
}
```

| Field | JSON type | Required | Value | Requirement |
| --- | --- | --- | --- | --- |
| `status` | string | Yes | `pass` | FR-021 |

The draft references the IETF health-check draft (`draft-inadarei-api-health-check-06`) but scopes the initial implementation to the single `status` property. No other health fields are required. The IETF page was not fetched.

`HEAD /health` returns the same status and headers with no body. Any other method on `/health` returns `405` (FR-023).

## Error envelope

All non-2xx JSON responses use the following shape. Field names are **Proposed** (OQ-16).

| Field | JSON type | Required | Constraints | Description |
| --- | --- | --- | --- | --- |
| `error_code` | string | Yes | Stable uppercase identifier from the table below | Machine-readable classification for client branching |
| `message` | string | Yes | Plain English; no PAN/CVV; no stack trace | Human-readable explanation |
| `details` | array of objects | No | Each object has `field` and `message`; no values | Field-level validation feedback |

```json
{
  "error_code": "VALIDATION_ERROR",
  "message": "The payment request is invalid.",
  "details": [
    {
      "field": "currency",
      "message": "must be one of GBP, USD, EUR"
    }
  ]
}
```

### Error code vocabulary

| Code | Typical status | Meaning | Requirement |
| --- | --- | --- | --- |
| `VALIDATION_ERROR` | 400 | One or more request fields violate a rule | FR-004, FR-036, FR-037 |
| `INVALID_REQUEST_BODY` | 400 | Body is not parseable or cannot be mapped | FR-052 |
| `INVALID_PAYMENT_ID` | 400 | Path identifier is not a UUID | FR-018 |
| `INVALID_IDEMPOTENCY_KEY` | 400 | Key is absent, empty, or longer than 32 characters | FR-029 |
| `IDEMPOTENCY_KEY_CONFLICT` | 409 | Key reused with a different request hash | FR-031 |
| `PAYMENT_IN_PROGRESS` | 409 | Same key and hash, original still pending | FR-030 |
| `PAYMENT_NOT_FOUND` | 404 | Valid UUID with no stored payment | FR-019 |
| `ROUTE_NOT_FOUND` | 404 | No such route | FR-024 |
| `METHOD_NOT_ALLOWED` | 405 | Route exists, method unsupported | FR-025 |
| `BANK_UNAVAILABLE` | 503 | Bank 503 or transport failure | FR-035 |
| `BANK_ERROR` | 502 | Bank response malformed or unexpected | FR-035 |
| `INTERNAL_ERROR` | 500 | Unexpected gateway failure | FR-036 |

Changing these names is allowed only with a coordinated update to this document, `requirements.md`, and `testing.md`. See OQ-16.

## Method and route matrix

| Route | `GET` | `POST` | `HEAD` | `PUT` / `PATCH` / `DELETE` | Other |
| --- | --- | --- | --- | --- | --- |
| `/payment` | 405 `METHOD_NOT_ALLOWED` | Create payment (201/200/400/409/502/503) | 405 | 405 | 405 |
| `/payment/{id}` | Retrieve (200/400/404) | 405 | Same as `GET`, no body | 405 | 405 |
| `/health` | 200 `{"status":"pass"}` | 405 | 200, no body | 405 | 405 |
| Any other path | 404 `ROUTE_NOT_FOUND` | 404 | 404 | 404 | 404 |

Notes:

- A path only matches `/payment/{id}` when the segment is present; `/payment` is a separate route.
- `OPTIONS` is not part of the initial CORS scope. Known routes treat it as an unsupported method (405); unknown routes return 404. No CORS response headers are required. See OQ-20.
- A 405 response SHOULD include an `Allow` header listing the supported methods for the route. See OQ-18.
- The method check occurs after route matching: an unknown route returns 404 regardless of method.

## Bank integration

The acquiring bank is the supplied Mountebank simulator. The gateway is a client of the simulator.

### Bank endpoint

| Item | Value | Source |
| --- | --- | --- |
| URL | `http://localhost:8080/payment` | Challenge "Calling the simulator" |
| Method | `POST` | Challenge; simulator imposter |
| Request content type | `application/json` | Simulator imposter |
| Response content type | `application/json` | Simulator imposter |

### Bank request body

| Field | JSON type | Required by simulator | Gateway value | Requirement |
| --- | --- | --- | --- | --- |
| `card_number` | string | Yes | Full PAN from the validated request, transient only | FR-033 |
| `expiry_date` | string | Yes | Expiry formatted `MM/YYYY`, zero-padded month | FR-033; OQ-08 |
| `currency` | string | Yes | Currency from the request | FR-033 |
| `amount` | integer | Yes | Amount from the request, minor units, unchanged | FR-033 |
| `cvv` | string | Yes | CVV from the request, transient only | FR-033 |

Example with placeholders:

```json
{
  "card_number": "<14-19 digit PAN>",
  "expiry_date": "04/2027",
  "currency": "GBP",
  "amount": 100,
  "cvv": "<3-4 digit CVV>"
}
```

### Bank response body

```json
{
  "authorized": true,
  "authorization_code": "0bb07405-6d44-4b50-a14f-7ae0beff13ad"
}
```

| Field | JSON type | Meaning |
| --- | --- | --- |
| `authorized` | boolean | `true` means authorised; `false` means declined |
| `authorization_code` | string | Bank-generated code; not part of the gateway response or storage |

### Simulator behaviour and gateway mapping

| Simulator condition | Simulator response | Gateway result | Requirement |
| --- | --- | --- | --- |
| Any required simulator field missing | `400 Bad Request` with `error_message` | Should not occur because the gateway validates first. If it does, treat as `BANK_ERROR` (502) and leave pending. | FR-033, FR-035 |
| Card number ends in `1`, `3`, `5`, `7`, or `9` | `200 OK`, `authorized: true`, random `authorization_code` | Persist `Authorized`, return 201 (or 200 replay) | FR-002, FR-034 |
| Card number ends in `2`, `4`, `6`, or `8` | `200 OK`, `authorized: false`, empty `authorization_code` | Persist `Declined`, return 201 (or 200 replay) | FR-003, FR-034 |
| Card number ends in `0` | `503 Service Unavailable` with empty body | Leave pending, return 503 `BANK_UNAVAILABLE` | FR-035 |
| Simulator unreachable or timeout | No response | Leave pending, return 503 `BANK_UNAVAILABLE` | FR-035, NFR-011 |
| Any other status or unparseable body | Any | Leave pending, return 502 `BANK_ERROR` | FR-035 |

The simulator's card-number rule applies to the **last digit of the full card number**. The gateway does not implement this rule itself; it must reflect the simulator's response.

## Status code summary

| Status | Used for | Requirements |
| --- | --- | --- |
| `200 OK` | Successful retrieval, idempotent replay, health, `HEAD` | FR-020, FR-021, FR-026, FR-030 |
| `201 Created` | New payment that reached a final status | FR-001, FR-012; OQ-04 |
| `400 Bad Request` | Field validation, malformed body, malformed UUID, idempotency key problem | FR-004, FR-005 to FR-011, FR-018, FR-029, FR-052 |
| `404 Not Found` | Unknown route, unknown payment | FR-019, FR-024 |
| `405 Method Not Allowed` | Unsupported method on a known route | FR-023, FR-025 |
| `409 Conflict` | Idempotency key/hash mismatch, payment in progress | FR-030, FR-031 |
| `500 Internal Server Error` | Unexpected gateway failure | FR-036 |
| `502 Bad Gateway` | Unexpected bank response | FR-035 |
| `503 Service Unavailable` | Bank unavailable | FR-035 |

## Examples by scenario

### Authorized payment

Request: valid body, odd-ending simulator card, new key. Response: `201`, `status: Authorized`, bank called once, row stored with `Authorized`.

### Declined payment

Request: valid body, non-zero even-ending simulator card, new key. Response: `201`, `status: Declined`, bank called once, row stored with `Declined`.

### Bank unavailable

Request: valid body, zero-ending simulator card, new key. Response: `503`, `error_code: BANK_UNAVAILABLE`; row stored with null status; no final status. A later `GET` exposes the pending state per OQ-11.

### Idempotent retry

Request: same body and same `Idempotency-Key` after an authorized payment. Response: `200`, same body and `id`; bank call count unchanged.

### Idempotency conflict

Request: same `Idempotency-Key`, different amount. Response: `409`, `IDEMPOTENCY_KEY_CONFLICT`; bank call count unchanged; original row unchanged.

### Invalid request

Request: card number with 13 digits and expiry month 13. Response: `400`, `VALIDATION_ERROR`, details naming both fields; no row, no bank call.

### Unknown payment

Request: `GET /payment/6fa459ea-ee8a-4d8f-9c3e-2d6b8f1c9a10` for an unused UUID. Response: `404`, `PAYMENT_NOT_FOUND`.

### Malformed payment ID

Request: `GET /payment/not-a-uuid`. Response: `400`, `INVALID_PAYMENT_ID`.

### Unsupported route and method

Request: `GET /payment/extra/segment`. Response: `404`, `ROUTE_NOT_FOUND`. Request: `DELETE /payment/{id}`. Response: `405`, `METHOD_NOT_ALLOWED`, with `Allow: GET, HEAD`.
