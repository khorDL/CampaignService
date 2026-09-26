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

## Troubleshooting

| Problem | Fix |
|---|---|
| Port 8080 already in use | Stop the other process. On Windows PowerShell: `Stop-Process -Id (Get-NetTCPConnection -LocalPort 8080 -State Listen).OwningProcess -Force` |
| Changes to settings don't take effect | Restart the app; there is no hot reload |
| `422` when creating Globex campaigns | Its quota (10 campaigns / 500 messages) is used up. Reset with `docker compose down -v` |
| Second identical campaign shows all `SKIPPED` | That's the 5-minute deduplication rule. Change the template text. |
| SMS/PUSH jobs stay `PENDING` at night | That's the quiet-hours rule (22:00-08:00, recipient's time). Use `transactional=true` or EMAIL. |
| Postman `ENOENT` for the CSV file | Set Postman's working directory to the project folder |
| Tests fail to start | Docker isn't running (Testcontainers needs it) |
