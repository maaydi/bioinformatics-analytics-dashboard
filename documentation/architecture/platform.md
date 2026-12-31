# Platform architecture

[Developer home](../README.md) | [System architecture](system.md) | [Local development](../local-development.md)

## Gateway routes

| Public path | Service | Path seen by the service |
|---|---|---|
| `/api/genes/**`, `/api/autocomplete/**`, `/api/saved-filters/**` | Gene | Unchanged |
| `/api/analytics/**` | Analytics | `/api/v1/analytics/**` |
| `/api/admin/import/**` | Import | `/api/v1/admin/import/**` |
| `/api/auth/**` | Auth | `/api/v1/auth/**` |
| `/api/v1/exports/**` | Export | Unchanged |
| `/api/v1/admin/audit/**` | Audit | Unchanged |

Routes live in [api-gateway.yml](../../backend-config/api-gateway.yml) and find services through Eureka (`lb://`). Each route has a Redis rate limit per user (10 requests per second; gene allows bursts of 20, because Gene Explorer sends 11 requests when it opens) and a circuit breaker with a 30-second time limit (120 seconds for gene). If a service is unavailable or too slow, [FallbackConfig](../../backend/infrastructure/api-gateway/src/main/java/com/bioinformatics/apigateway/config/FallbackConfig.java) answers `503` or `504`. This also happens for up to about a minute after a service starts, until the gateway finds it in Eureka.

The browser reaches the gateway through [nginx](../../frontend/devops/nginx/nginx.conf) in containers, or through the [Angular dev proxy](../../frontend/proxy.conf.json) when you run `npm start`.

## Ports

| Component | Default port | On the host with Compose | Kubernetes NodePort |
|---|---|---|---|
| Frontend | 80 | 80 | 30000 |
| API gateway | 8080 | 8080 | 30080 |
| Auth, analytics, import, gene, export, audit | 8081, 8082, 8083, 8084, 8085, 8089 | Not published | Not published |
| Config Server | 8888 | 8888 | Not published |
| Eureka | 8761 | 8761 | 30761 |
| PostgreSQL primary, replica | 5432 | 5432, 5433 | Not published |
| Redis | 6379 | 6379 | Not published |
| Gitea | 3000 | 3000 | 30300 |
| Zipkin | 9411 | 9411 | 30941 |

With the `dev` Spring profile, services use a random port and register it in Eureka.

## Configuration

Services load shared settings plus their own file from Config Server, which reads a **Git repository hosted in Gitea**. The files in [`backend-config/`](../../backend-config/) are the source you publish there. Editing them in this checkout does not change a running stack until you push them to Gitea and restart the service. See the [Gitea setup](../../backend-config/README.md#1-gitea-setup-steps-one-time).

## Shared runtime behavior

These features come from `common-starter`.

| Concern | Behavior |
|---|---|
| Datasource routing | `@Transactional(readOnly = true)` uses the replica, everything else the primary. Replica reads can lag behind writes. |
| Caching | Redis, 6 hours by default. A service registers its caches through [CacheRegistryProvider](../../backend/libs/common-starter/src/main/java/com/bioinformatics/common/config/cache/CacheRegistryProvider.java). |
| Rate limiting | `@RateLimited` on controller methods, on top of the gateway limit. Set `APP_RATE_LIMITER_ENABLED=false` to disable it. |
| Correlation | `X-Correlation-Id` follows a request through HTTP, logs, and Kafka. Traces go to Zipkin. |
| Errors | [GlobalExceptionHandler](../../backend/libs/common-starter/src/main/java/com/bioinformatics/common/exception/GlobalExceptionHandler.java) turns exceptions into the [error body](../api-contract.md#errors). |

## Compose and Kubernetes

| | Docker Compose | Kubernetes |
|---|---|---|
| Definition | [docker-compose.yml](../../docker-compose.yml) | [`devops/kubernetes/`](../../devops/kubernetes/), namespace `bio-dashboard` |
| Settings | Root `.env`, `prod` Spring profile | ConfigMaps and Secrets; the root `.env` is not read |

The Dockerfiles copy artifacts you built beforehand. `docker compose up --build` does not compile them.

**Start order on a fresh database:** PostgreSQL replica, then gene-service (creates the catalog), then analytics (its views query the catalog). Compose does not declare the last two dependencies. On Kubernetes, also wait for the [Kafka topic job](../../devops/kubernetes/kafka-init-topics/job.yaml).

For environment-specific wiring, see the [backend-config guide](../../backend-config/README.md).
