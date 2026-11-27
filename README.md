# Instructions for candidates

This is the Java version of the Payment Gateway challenge. If you haven't already read this [README.md](https://github.com/cko-recruitment/) on the details of this exercise, please do so now.

## Requirements
- JDK 17
- Docker

## Template structure

src/ - A skeleton SpringBoot Application

test/ - Some simple JUnit tests

imposters/ - contains the bank simulator configuration. Don't change this

.editorconfig - don't change this. It ensures a consistent set of rules for submissions when reformatting code

docker-compose.yml - configures the bank simulator


## API Documentation
For documentation openAPI is included, and it can be found under the following url: **http://localhost:8090/swagger-ui/index.html**

**Feel free to change the structure of the solution, use a different library etc.**
---

# Solution

## Running it

```bash
# Start the bank simulator, then the gateway
docker compose up -d
./gradlew bootRun

# Tests
./gradlew test
```

The gateway listens on `http://localhost:8090`. The bank URL is configured with `BANK_SIMULATOR_URL`
(default `http://localhost:8080`).

## API

### `POST /payments`

```json
{
  "card_number": "2222405343248877",
  "expiry_month": 4,
  "expiry_year": 2030,
  "currency": "GBP",
  "amount": 100,
  "cvv": "123"
}
```

| Outcome                         | HTTP status       | Body                                                  |
|---------------------------------|-------------------|-------------------------------------------------------|
| Authorized by the bank          | `201 Created`     | payment with `"status": "Authorized"`                 |
| Declined by the bank            | `201 Created`     | payment with `"status": "Declined"`                   |
| Rejected (invalid request)      | `400 Bad Request` | `"status": "Rejected"` plus a list of `errors`        |
| Bank unavailable / bank error   | `502 Bad Gateway` | `message` asking the merchant to retry                |

Example payment response:

```json
{
  "id": "b893d248-cde1-4a34-a7bf-d04628a7ee2b",
  "status": "Authorized",
  "card_number_last_four": "8877",
  "expiry_month": 4,
  "expiry_year": 2030,
  "currency": "GBP",
  "amount": 100
}
```

### `GET /payments/{id}`

Returns `200` with the same payment shape as above, or `404` if the id is unknown.

OpenAPI docs: http://localhost:8090/swagger-ui/index.html

## Design decisions

- **Layers kept simple**: controller -> service -> `BankClient` + in-memory `PaymentsRepository`.
  No extra abstractions (interfaces, mappers) since there is only one implementation of each.
- **Validation** is declarative with Bean Validation on the `PostPaymentRequest` record. Expiry
  month + year is checked together using `YearMonth`.
- **Rejected payments are not stored** and the bank is never called, as the requirement says no
  payment is created. They return `400` with `status: Rejected` so the merchant gets the same
  status vocabulary in every case.
- **Declined is a `201`**: the payment was successfully created and processed; the bank's decision
  is a business outcome, not an HTTP error.
- **Bank failures (`503`, timeouts, connection errors) return `502 Bad Gateway`**. Nothing is
  stored because we don't know the outcome. 10s connect/read timeouts are kept from the template.
- **Card data**: the full card number and CVV are only held in memory for the bank call. Only the
  last four digits are stored/returned and `toString()` on the request never prints the PAN/CVV, so
  they can't leak into logs. `card_number_last_four` is a `String` so leading zeros are kept
  (e.g. `0123`).
- **JSON is snake_case** everywhere (request, response, errors) to match the bank API.
  Decimal amounts like `10.5` are rejected rather than silently truncated.
- **Repository** uses a `ConcurrentHashMap` since requests are handled concurrently.

## Scope

The brief asks for simple code focused on the functional requirements and warns against
over-engineering, so the solution only covers processing and retrieving payments. CI, a gateway
Dockerfile and Actuator health/metrics endpoints were deliberately left out (see "What I'd do
next").

A few things go slightly beyond the requirements table but are kept because the brief implies them:

- **`502 Bad Gateway` on bank failure**: the brief's simulator returns `503` for cards ending in
  `0`, so this case has to be handled. It isn't Declined (the bank made no decision) or Rejected
  (the request was valid), so a retryable `502` is returned and nothing is stored.
- **PAN/CVV kept out of logs**: the brief calls returning a full card number "a serious compliance
  risk"; the same applies to logs, so `toString()` only prints the last four digits.
- **Template classes simplified**: `GetPaymentResponse` and `PostPaymentResponse` had identical
  fields, so they were merged into one `PaymentResponse` record; the unused
  `EventProcessingException` was removed.

## Assumptions

- Supported currencies: `GBP`, `USD`, `EUR` (max 3 as per the brief).
- Amount must be a positive integer (minor units). Zero-amount payments aren't supported.
- A card expiring in the current month is treated as expired (expiry must be strictly in the
  future, as per the brief).
- No authentication / merchant identity is required for this phase.

## Logging

- One log line per payment outcome with the payment id and status, rejections with the failing
  fields, and bank failures at `ERROR` level. No sensitive card data is logged.

## Testing

- `PaymentGatewayControllerTest`: full Spring context with MockMvc and a mocked `BankClient`.
  Covers authorized, declined, rejected (each validation rule), expired card, bank unavailable,
  and retrieving existing/unknown payments.
- `BankClientTest`: uses `MockRestServiceServer` to check the exact request sent to the bank
  (`expiry_date` formatted as `MM/yyyy`) and that a `503` is turned into `BankUnavailableException`.
- Verified manually end-to-end against the Mountebank simulator using `docker compose`.

## What I'd do next (out of scope here)

- Idempotency key on `POST /payments` so merchants can safely retry after a `502`/timeout.
- Real persistence, merchant authentication, and storing the bank authorization code.
- Correlation ids in logs, tracing, and business metrics (authorized/declined/rejected counts).
- Retries/circuit breaker around the bank call.
- CI pipeline (build + tests on every PR), a Dockerfile for the gateway, and health/metrics
  endpoints (Spring Boot Actuator) for running it in production.
