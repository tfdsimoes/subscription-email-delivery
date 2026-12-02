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

## Email consumer

`email-service` is a headless Redis Streams consumer with no public HTTP listener. It reads `winner-notifications` as a consumer group and expects each entry to contain the JSON event in its `payload` field. It logs a delivery confirmation rather than sending through a real email provider. Processed event IDs are stored in Redis to suppress duplicate confirmations; this does not provide exactly-once stdout delivery across process crashes (a crash after reserving the ID but before writing the log can suppress that confirmation).

Redis uses Spring Boot's `spring.data.redis.*` settings; `REDIS_HOST`, `REDIS_PORT`, and `REDIS_PASSWORD` override the defaults (`localhost`, `6379`, and no password). `EMAIL_CONSUMER_GROUP` defaults to `email-consumers`; `EMAIL_CONSUMER_MEMBER` defaults to `email-service`; `EMAIL_CONSUMER_MAX_DELIVERY_ATTEMPTS` defaults to `5`; and `EMAIL_CONSUMER_PENDING_IDLE` defaults to `PT1M`. Pending entries for this member are retried; entries abandoned by another member are claimed after the idle duration. Use a unique, stable member name per replica. Failed entries remain pending for retry and are moved to `<winner-notifications-stream>-dead-letter` after the configured attempt limit.
