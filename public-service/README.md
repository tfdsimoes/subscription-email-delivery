# Public service

`POST /subscriptions` accepts JSON such as `{"email":"reader@example.com"}`. A successful request returns `202 Accepted` with a `subscriptionId` only after a `PublicSubscriptionCreatedV1` event has been enqueued on the configured Redis stream. Redis is configured with `REDIS_HOST` and `REDIS_PORT`; the stream name can be changed with `PUBLIC_SUBSCRIPTIONS_STREAM` (default: `public-subscriptions`).

Every accepted request creates a distinct subscription. Retrying without a client-provided idempotency token creates another submission; this endpoint does not deduplicate retries. Invalid or missing email addresses return shared Problem Details. If Redis cannot accept the event, the endpoint returns `503` Problem Details instead of reporting success.

The endpoint is public and does not require the service-to-service API key. OpenAPI documentation is available at `/swagger-ui.html`.