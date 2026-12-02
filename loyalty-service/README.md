# Loyalty service

Provides a loyalty profile simulation at `GET /loyalty?emailAddress=...`. The response
includes the requested address as `email`, a generated points balance from 0 to 5,000,
and a UTC registration timestamp within the previous five calendar years.

The shared API-key filter protects requests with the `X-Api-Key` header. Set the
required `LOYALTY_SERVICE_API_KEY` environment variable when starting the service.
