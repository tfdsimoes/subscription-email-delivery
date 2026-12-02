# subscription-email-delivery

Small project of subscription email.

## Architecture and request flow

The reactor contains five modules: `public-service` accepts subscriptions, `loyalty-service` provides loyalty profiles, `priority-sale-service` selects winners, `email-service` consumes winner notifications, and `common` shares event, Redis, API-key, and error-handling support. Redis Streams connect the services; Redis also stores the queue and consumer state.

`POST /subscriptions` accepts a JSON body such as `{"email":"reader@example.com"}`. It returns `202 Accepted` with `{"subscriptionId":"..."}` after enqueueing a distinct subscription event on `public-subscriptions`. Missing or invalid email addresses return `400` Problem Details; an unavailable queue returns `503`. Requests are not deduplicated.

The priority-sale service reads each event, fetches a loyalty profile, and ranks entries by points descending, registration date ascending, then subscription ID ascending. It atomically selects at most one winner per Redis-server minute and publishes a versioned notification to `winner-notifications`. The email consumer logs a delivery confirmation; it does not send email.

`GET /loyalty?emailAddress=reader%40example.com` returns a simulated profile such as `{"email":"reader@example.com","points":1200,"registrationDate":"2026-01-15T12:00:00Z"}`. Points (0–5,000) and registration date (within the previous five years) are generated per request, not read from stored loyalty data. `loyalty-service` requires `LOYALTY_SERVICE_API_KEY` at startup; it configures the shared `security.api-key` filter, and callers send its value in `X-Api-Key`.

## Build

Use Java 25 with the Maven Wrapper at the repository root:

- Windows: `mvnw.cmd clean verify`
- macOS/Linux: `./mvnw clean verify`

As of 2026-12-02, this build baseline pins Java 25, Apache Maven 3.10.2, and Spring Boot 4.2.0. Java is pinned in the root POM's `java.version` property, Maven in `.mvn/wrapper/maven-wrapper.properties`, and Spring Boot in the root POM parent version. Check the upstream release pages when revisiting these pins:

- [Apache Maven downloads](https://maven.apache.org/download.cgi)
- [Spring Boot project](https://spring.io/projects/spring-boot)

## Shared infrastructure

The `common` module publishes versioned event contracts for the `public-subscriptions` and `winner-notifications` Redis streams. Stream names can be overridden with `subscription.redis.streams.public-subscriptions` and `subscription.redis.streams.winner-notifications`; event JSON uses the application's Boot-configured Jackson mapper. The module intentionally does not replace Boot's Redis template beans.

Servlet services that set a nonblank `security.api-key` receive the shared API-key filter. An absent property leaves the filter disabled; a configured blank or whitespace-only value fails startup. It uses `X-Api-Key`, returns RFC Problem Details for rejected requests, and leaves `/actuator/health` and its nested endpoints accessible. Expected API errors can use `ApiException`; the shared advice returns `application/problem+json` with status, title, detail, instance, and a stable `code` extension.

## Priority sale service

`priority-sale-service` consumes JSON `payload` fields from the shared `public-subscriptions` Redis stream, looks up loyalty profiles, and keeps its queue and idempotency markers in Redis. Winners are selected by points descending, registration date ascending, then subscription ID ascending. A Redis Lua script atomically claims the current Redis-server minute, removes the top entry, and appends a versioned event to `winner-notifications`. Malformed events and terminal downstream 4xx responses are dead-lettered immediately, except 408 and 429 responses, which are retried. Other transient processing failures remain pending and are retried after the configured idle period, up to `PRIORITY_SALE_MAX_PROCESSING_ATTEMPTS`; reaching that limit dead-letters the event before acknowledgement. DLQ writes are deduplicated by source stream ID so acknowledgement retries do not append duplicate entries. The DLQ stream is `<PRIORITY_SALE_REDIS_KEY_PREFIX>public-subscriptions:dead-letter` (default: `priority-sale:public-subscriptions:dead-letter`, with the default `priority-sale:` prefix); this suffix does not follow an overridden input stream name. It retains the original subscription payload, including email addresses, so restrict Redis/DLQ access and manage its retention accordingly. Its source-ID deduplication set, `<PRIORITY_SALE_REDIS_KEY_PREFIX>dead-lettered-source-ids`, has no expiry; retain or clear it only in coordination with DLQ replay/retention. A rotating paged claim cursor prevents a large pending backlog from being stuck behind its oldest entries.

Configure `REDIS_URL`, `LOYALTY_SERVICE_BASE_URL` (defaults to `http://localhost:8081`), and required `LOYALTY_SERVICE_API_KEY` before starting the service; priority-sale sends that key to loyalty in `X-Api-Key`. `LOYALTY_CONNECT_TIMEOUT` and `LOYALTY_READ_TIMEOUT` default to two/five seconds. `PRIORITY_SALE_MAX_PROCESSING_ATTEMPTS` defaults to five; `PRIORITY_SALE_SCHEDULER_POOL_SIZE` defaults to two. The service exposes only the actuator health endpoint and has no public business API.

## Email consumer

`email-service` is a headless Redis Streams consumer with no public business API; in Compose it has an internal, health-only HTTP listener. It reads `winner-notifications` as a consumer group and expects each entry to contain the JSON event in its `payload` field. It logs a delivery confirmation rather than sending through a real email provider; confirmations include the event and winner IDs but omit the recipient address. Stdout delivery is at-least-once, not exactly-once: a crash after writing a confirmation but before the durable `completed` marker is saved can cause the pending event to be replayed and logged again. The event ID is included so repeated confirmations can be diagnosed.

Unlike `priority-sale-service`, which uses `REDIS_URL`, the email consumer uses Spring Boot's `spring.data.redis.*` settings; `REDIS_HOST`, `REDIS_PORT`, and `REDIS_PASSWORD` override the defaults (`localhost`, `6379`, and no password). `EMAIL_CONSUMER_GROUP` defaults to `email-consumers`; `EMAIL_CONSUMER_MEMBER` defaults to `email-service`; `EMAIL_CONSUMER_MAX_DELIVERY_ATTEMPTS` defaults to `5`; and `EMAIL_CONSUMER_PENDING_IDLE` defaults to `PT1M` and must be strictly positive (zero and negative durations are rejected). Pending entries for this member are retried; entries abandoned by another member are claimed after the idle duration. Use a unique, stable member name per replica.

Failed pending deliveries use exponential backoff from `EMAIL_CONSUMER_RETRY_INITIAL_BACKOFF` (`PT1S`) up to `EMAIL_CONSUMER_RETRY_MAX_BACKOFF` (`PT1M`). After the attempt limit, the original payload is retained in `<winner-notifications-stream>-dead-letter` (default: `winner-notifications-dead-letter`) for replay. This payload includes `recipientEmail` (PII), so restrict access to Redis and the DLQ accordingly. Its `failureType` field contains only the exception's simple class name; exception messages and stack traces are not copied. The DLQ index prevents repeated entries if acknowledgement needs retry. Processed-event markers expire after `EMAIL_CONSUMER_PROCESSED_EVENT_TTL` (`P30D`); retry counters expire after `EMAIL_CONSUMER_RETRY_STATE_TTL` (`P30D`); processing reservations expire after `EMAIL_CONSUMER_PROCESSING_LEASE` (`PT1M`); and DLQ deduplication markers expire after `EMAIL_CONSUMER_DEAD_LETTER_INDEX_TTL` (`P365D`). That TTL applies only to the deduplication index/markers; the DLQ stream has no configured expiry or trimming and needs separate retention management.

## Run the services with Docker Compose

Docker Engine (Docker Desktop on Windows/macOS) and the Docker Compose plugin are required. No local Java or Maven installation is needed for the container build. Each application image uses the root Maven Wrapper and builds its module together with reactor dependencies on Java 25. The runtime images run as a non-root user.

Compose requires `SERVICE_API_KEY` in `.env`. Create that ignored local environment file from `.env.example`, which sets `local-development-only-change-me`; this value is safe only for local development, so use a private value in shared environments and never commit `.env`.

```powershell
Copy-Item .env.example .env
docker compose up --build -d
docker compose ps
```

```shell
cp .env.example .env
docker compose up --build -d
docker compose ps
```

Compose publishes only `public-service` on `127.0.0.1:8080`. Loyalty, priority-sale, email, and Redis have no host-published ports and communicate on the private Compose network. `redis-data` is a named volume with Redis AOF enabled (`appendfsync everysec`).

Compose waits for Redis's `redis-cli ping` healthcheck before starting the public and email services. `priority-sale-service` also waits for both Redis and the loyalty HTTP health endpoint; loyalty has no service dependency. Application healthchecks call each service's `/actuator/health` endpoint, which returns an unsuccessful status when its Redis health indicator is down. The email consumer has an internal health-only HTTP listener for this check; it has no public business API. Check readiness and submit an example subscription:

```shell
curl -i http://localhost:8080/actuator/health
curl -i -X POST http://localhost:8080/subscriptions `
  -H "Content-Type: application/json" `
  -d '{"email":"reader@example.com"}'
```

The PowerShell continuation character is shown above; in a POSIX shell, replace each backtick with `\`. A successful subscription responds with `202 Accepted`. View service output with `docker compose logs -f`; logs remain on stdout and are not written to project files.

Loyalty is not published on a host port, so run its API example from the priority-sale container on the private network. Compose maps `SERVICE_API_KEY` from `.env` to `LOYALTY_SERVICE_API_KEY` in that container. In PowerShell, load the local key into the current process and pass it to `docker compose exec` and the request header:

```powershell
$env:SERVICE_API_KEY = (Get-Content .env | ConvertFrom-StringData).SERVICE_API_KEY
docker compose exec -e "LOYALTY_SERVICE_API_KEY=$env:SERVICE_API_KEY" priority-sale-service curl -i -H "X-Api-Key: $env:SERVICE_API_KEY" "http://loyalty-service:8080/loyalty?emailAddress=reader%40example.com"
```

In a POSIX shell, run the request inside the priority-sale container so it uses the key Compose mapped from `.env`:

```shell
docker compose exec priority-sale-service sh -c 'curl -i -H "X-Api-Key: $LOYALTY_SERVICE_API_KEY" "http://loyalty-service:8080/loyalty?emailAddress=reader%40example.com"'
```

Stop the stack gracefully with `docker compose down`; the Redis volume and stream/DLQ data are retained. `docker compose down -v` also deletes that data. Docker Engine and the Compose plugin must be running.

## Observability and API documentation

Check public-service readiness at `http://localhost:8080/actuator/health`. Internal services expose health endpoints for Compose checks. The public API's Swagger UI is at `http://localhost:8080/swagger-ui.html`, with its OpenAPI document at `http://localhost:8080/v3/api-docs`. The email confirmation is a log entry, not an outbound email.

## Development workflow

Create each `feat/<name>` or `fix/<name>` branch from `develop`, implement one focused change, open a pull request targeting `develop`, and address review feedback with corrections and another review as needed. Run the relevant checks before merging. Promote only verified work from `develop` to `main`.
