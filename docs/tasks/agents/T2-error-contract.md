# T2 — Error contract: codes, exception, handler, envelope

## Goal

Every non-2xx response uses one envelope shape. Every failure source maps to a stable code.

## Files

### `exception/ErrorCode.java`
Enum with `String code`, `HttpStatus status`, `String defaultMessage`:

| Constant | Code | Status |
| --- | --- | --- |
| `VALIDATION_ERROR` | `VALIDATION_ERROR` | 400 |
| `INVALID_REQUEST_BODY` | `INVALID_REQUEST_BODY` | 400 |
| `INVALID_PAYMENT_ID` | `INVALID_PAYMENT_ID` | 400 |
| `INVALID_IDEMPOTENCY_KEY` | `INVALID_IDEMPOTENCY_KEY` | 400 |
| `IDEMPOTENCY_KEY_CONFLICT` | `IDEMPOTENCY_KEY_CONFLICT` | 422 |
| `PAYMENT_IN_PROGRESS` | `PAYMENT_IN_PROGRESS` | 409 |
| `PAYMENT_NOT_FOUND` | `PAYMENT_NOT_FOUND` | 404 |
| `NOT_FOUND` | `NOT_FOUND` | 404 |
| `METHOD_NOT_ALLOWED` | `METHOD_NOT_ALLOWED` | 405 |
| `BANK_UNAVAILABLE` | `BANK_UNAVAILABLE` | 503 |
| `BANK_ERROR` | `BANK_ERROR` | 502 |
| `INTERNAL_ERROR` | `INTERNAL_ERROR` | 500 |

Default messages are plain English, for example "The payment request is invalid.",
"An unexpected error occurred.", "The payment is still being processed.". No message may name a
value from the request.

### `model/ErrorDetail.java`
`record ErrorDetail(String field, String message)`. Messages name a rule, never a submitted value.

### `model/ErrorResponse.java`
`record ErrorResponse(String error, String message, List<ErrorDetail> details)` annotated
`@JsonInclude(JsonInclude.Include.NON_NULL)` so non-validation errors omit `details` entirely.

### `exception/ApiException.java`
`RuntimeException` with `ErrorCode code`, `List<ErrorDetail> details` (nullable). Message defaults
to `code.getDefaultMessage()`. Factories: `ApiException(ErrorCode)`,
`ApiException(ErrorCode, String message)`, `static ApiException validation(List<ErrorDetail>)`
(VALIDATION_ERROR with details). Never build a message from request fields.

### `exception/CommonExceptionHandler.java`
`@RestControllerAdvice`, every method returns `ResponseEntity<ErrorResponse>` with
`Content-Type: application/json`:

| Exception | Response |
| --- | --- |
| `ApiException` | code status, code, its message and details |
| `HttpMessageNotReadableException` | 400 `INVALID_REQUEST_BODY` |
| `HttpMediaTypeNotSupportedException` | 400 `INVALID_REQUEST_BODY` |
| `HttpRequestMethodNotSupportedException` | 405 `METHOD_NOT_ALLOWED` + `Allow` header built from `getSupportedHttpMethods()` |
| `NoHandlerFoundException` | 404 `NOT_FOUND` |
| `HttpMediaTypeNotAcceptableException` | 406 is not in scope — return 500 `INTERNAL_ERROR` |
| any other `Exception` | 500 `INTERNAL_ERROR` |

Logging: log the exception type only. Do not log `getMessage()` of `HttpMessageNotReadableException`
— Jackson messages quote the offending input, which may be card data. Never return a stack trace,
SQL text, salt, or hash input.

## Tests — `exception/CommonExceptionHandlerTest.java`

Standalone MockMvc with a throwaway `@RestController` that raises each case plus
`setMessageConverters(new MappingJackson2HttpMessageConverter(new JacksonConfiguration().objectMapper()))`.
Assert: status and `error` code per row above; `message` present and non-empty; `details` present and
array-shaped only for `VALIDATION_ERROR`; `Allow` header for the 405 case; the generic case returns
`INTERNAL_ERROR` and the response body contains no exception class name or stack trace.

## Done when

`./gradlew test --tests '*CommonExceptionHandlerTest*'` passes and no handler method accepts request
values into its message text.
