# subscription-email-delivery

Small project of subscription email.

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

`priority-sale-service` consumes JSON `payload` fields from the shared `public-subscriptions` Redis stream, looks up loyalty profiles, and keeps its queue and idempotency markers in Redis. Winners are selected by points descending, registration date ascending, then subscription ID ascending. A Redis Lua script atomically claims the current Redis-server minute, removes the top entry, and appends a versioned event to `winner-notifications`. Malformed events and terminal downstream 4xx responses are dead-lettered immediately, except 408 and 429 responses, which are retried. Other transient processing failures remain pending and are retried after the configured idle period, up to `PRIORITY_SALE_MAX_PROCESSING_ATTEMPTS`; reaching that limit dead-letters the event before acknowledgement. Retries are bounded. DLQ writes are deduplicated by source stream ID so acknowledgement retries do not append duplicate entries. The DLQ stream is `<PRIORITY_SALE_REDIS_KEY_PREFIX>public-subscriptions:dead-letter` (default: `priority-sale:public-subscriptions:dead-letter`). A rotating paged claim cursor prevents a large pending backlog from being stuck behind its oldest entries.

Configure `REDIS_URL`, `LOYALTY_SERVICE_BASE_URL` (defaults to `http://localhost:8081`), and required `LOYALTY_SERVICE_API_KEY` before starting the service. `LOYALTY_CONNECT_TIMEOUT` and `LOYALTY_READ_TIMEOUT` default to two/five seconds. `PRIORITY_SALE_MAX_PROCESSING_ATTEMPTS` defaults to five; `PRIORITY_SALE_SCHEDULER_POOL_SIZE` defaults to two. The service exposes only the actuator health endpoint and has no public business API.
