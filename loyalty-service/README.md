# Loyalty service

Provides an internal loyalty profile simulation at `POST /internal/loyalty/profile`.
Send JSON with an `emailAddress` field containing a valid email address. The response
includes the same email address, a generated points balance from 0 to 5,000, and a
UTC registration timestamp from the previous five years through the current time.

The shared API-key filter protects requests with the `X-Api-Key` header. Set the
required `LOYALTY_SERVICE_API_KEY` environment variable when starting the service.
