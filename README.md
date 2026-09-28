# Campaign Service
This is a multi-tenant notification and campaign service which built for take-home assessment (Backend Only)

A tenant uploads a CSV of recipients plus a message template. The service:
1. stores the campaign;
2. fans it out into one job per recipient;
3. delivers the jobs **in the background** through simulated EMAIL, SMS and PUSH providers.

On the way it applies business rules, retries, rate limiting and a circuit breaker.

**Stack:**
- Spring Boot 4.1.1, Java 21, Maven wrapper, PostgreSQL 17, Flyway, Resilience4j, virtual threads, Lombok, Testcontainers for integration tests

`docker-compose.yml` also starts Redis, but the code does not use it yet.

## Quick start

To start you need to run
docker compose up -d
./mvnw spring-boot:run
curl http://localhost:8080/actuator/health ```verify does the {"status":"UP"}

in first request try upload samples/recipients.csv.
./mvnw test ```docker must be running.

| Tenant | `X-Tenant-Id` header | Limits |
|---|---|---|
| Acme Bank | `11111111-1111-1111-1111-111111111111` | 100 campaigns, 1,000,000 messages |
| Globex Air | `22222222-2222-2222-2222-222222222222` | 10 campaigns, 500 messages (small on purpose, to test the credit check) |

## API reference

Every endpoint except `/actuator/**` and `/provider/**` needs the `X-Tenant-Id` header.
`X-Correlation-Id` is optional; it is echoed back, or generated if you don't send one.

| Method | Path | Description | Success |
|---|---|---|---|
| POST | `/campaigns` | Create a campaign (multipart form, see below) | `202` + `Location` |
| GET | `/campaigns` | List. Parameters: `status`, `channel`, `search`, `page`, `size` (max 100), `sort` (default `createdAt,desc`) | `200` |
| GET | `/campaigns/{id}` | Detail plus stats | `200` |
| POST | `/campaigns/{id}/retry-failures` | Requeue every FAILED job with a fresh retry budget | `202` |
| POST | `/suppressions` | Opt a recipient out. Body: `{"recipientId","channel"}` | `201` (`200` if it already exists) |
| GET | `/suppressions` | List the tenant's opt-outs | `200` |
| DELETE | `/suppressions?recipientId=&channel=` | Re-subscribe | `204` |
| POST | `/provider/{email\|sms\|push}/send` | Simulated provider. Header `Idempotency-Key`, body `{"to","message"}` | `200` / `429` / `5xx` |
| GET | `/actuator/health` | Health check | `200` |

**`POST /campaigns` form fields:**

| Field | Required | Notes |
|---|---|---|
| `file` | yes | CSV with the header `recipientId,email,phone` |
| `name` | yes | |
| `channel` | yes | `EMAIL`, `SMS` or `PUSH` |
| `template` | yes | Placeholders: `{{recipientId}}`, `{{email}}`, `{{phone}}` |
| `scheduleTime` | no | ISO-8601 with an offset, for example `2026-12-01T09:00:00+08:00`. Leave it out to send now. |
| `transactional` | no | `true` makes the campaign exempt from quiet hours |

**CSV rules:**
- EMAIL campaigns need `email`. SMS and PUSH campaigns need `phone`.
- Phones are normalized: +60 12-345 6789 as `+60123456789`.
- Letter case, spaces and an Excel BOM in the header are tolerated.
## Configuration

./mvnw test ```(Docker must be running)```

## Tests

```bash
./mvnw test                                        # all 143 tests (about 1 min, Docker must be running)
./mvnw test -Dtest=DeliveryWorkerIntegrationTest   # a single class
```

## Postman

Import `postman/campaign-api.postman_collection.json`. The collection variables `baseUrl`, `acmeTenant` and `globexTenant` are already set, and `campaignId` is filled in automatically when you run a **Create campaign** request.

There are 11 methods to try. The collection also includes extra copies of some requests that show the error cases (401, 400, 404).

| # | Method | Path | What to focus on |
|---|---|---|---|
| 1 | POST | `/campaigns` | **Header** `X-Tenant-Id`. **Body** `form-data`: `file` (type *File*, pick `samples/recipients.csv`), `name`, `channel` (`EMAIL` / `SMS` / `PUSH`), `template`; optional `scheduleTime`, `transactional`. Returns `202`; copy `campaignId` from the response. |
| 2 | GET | `/campaigns` | **Header** `X-Tenant-Id`. **Query params** (all optional): `status`, `channel`, `search`, `page`, `size` (max 100), `sort=createdAt,desc`. |
| 3 | GET | `/campaigns/{id}` | **Header** `X-Tenant-Id`. **Path** `id` = the `campaignId`. Another tenant's id returns `404`. |
| 4 | POST | `/campaigns/{id}/retry-failures` | **Header** `X-Tenant-Id`. **Path** `id`. No body. `409` if the campaign hasn't started yet. |
| 5 | POST | `/suppressions` | **Header** `X-Tenant-Id` and `Content-Type: application/json`. **Body** `{"recipientId":"cust-001","channel":"SMS"}`. `201` the first time, `200` after that. |
| 6 | GET | `/suppressions` | **Header** `X-Tenant-Id`. |
| 7 | DELETE | `/suppressions` | **Header** `X-Tenant-Id`. **Query params** `recipientId` and `channel` (both required). Returns `204`. |
| 8 | POST | `/provider/email/send` | **No** `X-Tenant-Id`. **Header** `Idempotency-Key` (required, change it on every call) and `Content-Type: application/json`. **Body** `{"to":"a@b.com","message":"Hi"}`. |
| 9 | POST | `/provider/sms/send` | Same as #8, with `"to":"+60123456789"`. |
| 10 | POST | `/provider/push/send` | Same as #8, with `"to":"+60123456789"`. |
| 11 | GET | `/actuator/health` | No headers. Expect `{"status":"UP"}`. |

**Common responses:**
- **`401`:** the `X-Tenant-Id` header is missing or the tenant is unknown.
- **`400`:** the tenant id is malformed, the channel is invalid, or the CSV is bad.
- **`422`:** the credit limit was hit. Globex allows only 10 campaigns / 500 messages; reset with `docker compose down -v`.
- **Provider calls:** `429` or `5xx` are normal, because the simulator is rate-limited and fails 15-25% of the time. Sending the same `Idempotency-Key` again returns `"duplicate": true`.
- **`ENOENT` for the CSV:** re-select the file in the **Body** tab, or set Postman's working directory to the project folder.
