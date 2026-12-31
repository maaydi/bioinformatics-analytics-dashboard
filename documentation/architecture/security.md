# Security and trust model

[Developer home](../README.md) | [System architecture](system.md) | [Auth service](../services/auth-service.md)

## Request path

1. The **gateway** removes client-supplied `X-User-*`, `X-Internal-*`, and `X-Service-*` headers, validates the bearer JWT, and returns `401` if it is missing or invalid. Only `POST /api/auth/login` and `POST /api/auth/refresh` are public.
2. The gateway returns `404` for `/internal/**` and for any path outside `/api` and `/actuator`.
3. **Each service validates the JWT again** and applies its own role checks. Services do not trust identity headers from the gateway (`app.security.header-auth.enabled=false`).
4. **Angular guards** only control navigation. They are not a security boundary.

Tokens are signed with HS256, so the gateway and all services need the same `APP_JWT_SECRET`.

## Token types

| Type | Default lifetime | Used for | Grants |
|---|---|---|---|
| `access` | 1 hour | Browser calls | `ROLE_USER` or `ROLE_ADMIN` |
| `refresh` | 7 days, replaced on each use | `POST /api/auth/refresh` only | Nothing else |
| `service` | 5 minutes | Service-to-service calls | `SCOPE_*`, for one audience |

Logout and password change revoke refresh tokens. An access token that was already issued stays valid until it expires.

## Authorization matrix

| Endpoints (gateway paths) | Access |
|---|---|
| `POST /api/auth/login`, `POST /api/auth/refresh` | Public |
| `POST /api/auth/logout`, `PUT /api/auth/password` | Any signed-in user |
| `POST /api/auth/service-token` | ADMIN |
| `/api/genes/**`, `/api/autocomplete`, `/api/analytics/**` | USER, ADMIN |
| `/api/saved-filters` | USER, ADMIN. Load or delete one filter: owner or ADMIN |
| `/api/v1/exports/**` | USER, ADMIN. A pipeline is available to its owner only |
| `/api/admin/import/**`, `/api/v1/admin/audit` | ADMIN |

## Service-to-service calls

Import and export call gene-service under `/internal/v1/**`, directly and never through the gateway. They send a service token with audience `gene-service`. Its `act.sub` claim carries the user who started the job.

| Internal route | Caller | Required scope |
|---|---|---|
| `GET /internal/v1/saved-filters/{id}` | Import | `catalog:read`, and `act.sub` must own the filter |
| `POST /internal/v1/exports/gene-count` | Export | `catalog:export-count` |
| `POST /internal/v1/protein-ingestions/{ingestionId}/entries` and `/completion` | None yet ([ARCH-002](../implementation/ARCH-002/plan.md) P5: import) | `catalog:write` |
| `GET /internal/v1/protein-entries/{accession}`, `POST /internal/v1/protein-entries/search` | None yet | `catalog:read` |
| `POST /internal/v1/protein-entries/statistics` | None yet ([ARCH-002](../implementation/ARCH-002/plan.md) P6: analytics) | `catalog:read` |

For now, callers create these tokens themselves with [ServiceTokenMinter](../../backend/libs/common-starter/src/main/java/com/bioinformatics/common/config/security/ServiceTokenMinter.java). The intended issuer is `POST /api/v1/auth/client-credentials`. It uses HTTP Basic and must be called directly on auth-service, because the gateway accepts bearer tokens only. No service client is enabled by default.

## Where to change it

| Change | Start at |
|---|---|
| Gateway token check and public paths | [JwtGatewayFilter](../../backend/infrastructure/api-gateway/src/main/java/com/bioinformatics/apigateway/filter/JwtGatewayFilter.java), [api-gateway.yml](../../backend-config/api-gateway.yml) |
| JWT validation shared by services | [ResourceServerSecurityConfigurer](../../backend/libs/common-starter/src/main/java/com/bioinformatics/common/config/security/ResourceServerSecurityConfigurer.java) |
| Roles for one endpoint | `@PreAuthorize` on the controller, and that service's `SecurityConfig` |
| Internal scopes | [Gene SecurityConfig](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/config/SecurityConfig.java). Tests: [InternalSecurityChainTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/config/InternalSecurityChainTest.java), [TrustModelHardeningTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/config/TrustModelHardeningTest.java) |
