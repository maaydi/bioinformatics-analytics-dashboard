## 1. Gitea Setup Steps (One-time)

Run `docker compose up gitea-db gitea-server`:

1. **Open** `http://localhost:3000`
2. **Run install wizard** → set admin account
3. **Create organization:** `bioinformatics`
4. **Create repository:** `config-repo` (initialize with README)
5. **Create a user** `config-user` (or use your admin) and generate an **Access Token** with `repo` scope
6. **Clone locally, add `YAML`files , push:**

```bash
git clone http://localhost:3000/bioinformatics/config-repo.git
cd config-repo
# ... copy application.yml and the service/profile files from backend-config ...
git add .
git commit -m "Initial config"
git push origin main
```

### Fresh database baselines (all services)

This release targets fresh databases only. Every existing service starts from a V1
baseline (gene and auth also have a V2); do not reuse an old schema or Flyway history, run Flyway repair/baseline,
or replay the removed upgrade scripts. Provision an empty database explicitly.
This change does not delete running databases or Docker volumes.

| Service | Flyway location | Default schema |
|---------|-----------------|----------------|
| gene-service | `classpath:migration` | `public` |
| auth-service | `classpath:db/migration` | `auth` |
| import-service | `classpath:db/migration` | `import_batch` |
| analytics-service | `classpath:db/migration` | `analytics` |
| export-service | `classpath:db/migration` | `export_data` |
| audit-service | `classpath:migration` | `audit_log` |

Publish the updated shared and service config together. Automatic baselining is
disabled and migration validation is enabled. Each service owns its schema's
Flyway history. Start gene-service before analytics: current analytics views need
the catalog tables. Shared PostgreSQL and existing import/export/analytics catalog
reads remain in place; `gene_data` role isolation and API-backed readers are later
ARCH-002 phases. Auth's existing seed accounts are unchanged by this reset.
Rollback to old migration scripts is not supported against these new histories.
Recreate a disposable environment explicitly rather than mixing migration chains.
Use a clean Maven build (`mvn -f backend\pom.xml clean test`) so deleted migration
resources cannot linger in `target` or packaged JARs. The PostgreSQL
`FreshDatabaseMigrationTest` in gene-service validates all six source baselines
and their independent histories on a disposable container.

### Audit service configuration

All six business-service base files explicitly set `app.audit.enabled=true`.
Deploy these files before/with the P1 starter: broker configuration alone no longer
activates audit instrumentation. `app.legacy-catalog.enabled=true` is temporary and
set only for gene/import/export/analytics while they still use shared catalog code.
Auth and audit do not load catalog entities, repositories or UniProt clients.

Publish `audit-service.yml`, `audit-service-dev.yml`, and `audit-service-prod.yml`
to the config repository alongside `application.yml`. Config Server combines
the shared configuration, the service configuration, and the active profile's
overrides for the `audit-service` application.

The base configuration uses the `audit_log` database schema, Flyway migrations
from `classpath:migration`, and the `audit-logger` Kafka consumer group with
manual acknowledgements. Development uses a random port; production uses
port `8089` and requires `SPRING_DATA_REDIS_HOST`, `REDIS_PASSWORD`, and
`EUREKA_CLIENT_SERVICE_URL_DEFAULTZONE`. Database connection settings remain
in the service's environment-backed local configuration.

The gateway routes `/api/v1/admin/audit/**` directly to `lb://audit-service`,
without rewriting the audit controller's path. The route uses the shared Redis
rate limiter and `auditServiceCircuitBreaker`; requests still require authentication
and the audit controller's `ADMIN` role. Publish the updated `api-gateway.yml`
to the config repository and restart the gateway to activate the route.

The audit service authenticates bearer JWTs. Its local security chain permits
`/actuator/health` and child probe paths, requires `ADMIN` for `/api/v1/admin/audit/**`,
and requires authentication for every other request. Method security also enforces
the audit controller's role check. Gateway identity headers are not trusted by default.

### Service client credentials

Call `POST /api/v1/auth/client-credentials` directly on auth-service over a trusted
TLS connection. Use HTTP Basic with the registered service ID and its secret.
Human credentials, bearer authentication, and gateway identity headers do not
authenticate this endpoint.

Provision each registration in auth-service's private configuration under
`app.service-auth.clients`. The map key becomes the JWT subject. For example:

```yaml
app:
  service-auth:
    clients:
      import-service:
        secret-hash: "${IMPORT_SERVICE_CLIENT_BCRYPT_HASH}"
        audience: gene-service
        scopes: [catalog:read]
```

Provide a BCrypt hash through deployment secrets, not in Git. Give the
corresponding secret only to the client. No clients are enabled by default.
The registered audience and scopes cannot be overridden by the request. Omit
the body for service-only calls; optionally send a JSON `actorToken` containing
a valid user access JWT to derive `act.sub` from that user's subject. Publish the
updated `auth-service.yml` for the endpoint's rate-limit policy. Feign can still
use interim signing until callers are switched over.

Publish `export-service.yml` with the shared `application.yml` when disabling header
authentication. Export jobs use interim service tokens scoped to
`catalog:export-count` to call `POST /internal/v1/exports/gene-count` on gene-service.
The job initiator is passed in `act.sub`; `X-Data-Provider` continues to select
PostgreSQL or UniProt without carrying identity.

### Servlet API rate limits

Publish the updated `application.yml` and all six service base files (gene-service,
auth, analytics, import, export and audit) together with the shared-starter/controller
changes. `application.yml` supplies `app.rate-limiter.enabled` and the default
`global` policy; each service file supplies its own complete `endpoints` list.
Spring replaces lists rather than merging their entries, so a profile-specific
`endpoints` override must include every named policy used by that service.
Development and production currently inherit the same policies.

| Service | API group / policy | Capacity and refill tokens per 60 seconds |
|---------|--------------------|------------------------------------------|
| All servlet services | Default `global` (saved filters; import listing; export listing, detail, deletion and field metadata) | 100 |
| gene-service | Gene list/search/count: `search` | 30 |
| gene-service | Gene detail: `detail` | 60 |
| gene-service | Typeahead: `autocomplete` | 120 |
| gene-service | Legacy CSV export: `export` | 10 |
| auth-service | `login` | 10 |
| auth-service | `refresh` | 20 |
| auth-service | `logout` | 30 |
| auth-service | `client-credentials` (authenticated service requests) | 20 |
| auth-service | `change-password`, `service-token` (separate budgets) | 5 each |
| import-service | File/remote job starts: `import` | 5 |
| import-service | Job polling: `status` | 120 |
| export-service | Creation/retry: `export` | 10 |
| export-service | Download URL/file: `download` | 20 |
| export-service | Job polling: `status` | 120 |
| analytics-service | Cached chart/KPI fan-out: `analytics` | 120 |
| analytics-service | Filtered chart fan-out: `analysis` | 60 |
| analytics-service | Two-subset comparison: `compare` | 10 |
| audit-service | Admin audit-history queries: `search` | 30 |

Budgets are shared by all methods with the same policy key, per client IP and
service instance. Polling, typeahead and chart fan-out get larger budgets than
job creation, credential checks and comparisons. Gene count uses `search`, not
`export`, so previewing a count does not consume an export budget. Capacity is
the initial burst; refill is greedy, so these are not fixed-window maxima.
`global` is only the default annotation key, not a second cumulative cap.

Set `APP_RATE_LIMITER_ENABLED=false` to disable servlet throttling. Override any
policy with `APP_RATE_LIMITER_<POLICY>_CAPACITY`, `_TOKENS` and `_SECONDS`, replacing
hyphens with underscores (for example `APP_RATE_LIMITER_CHANGE_PASSWORD_CAPACITY`).
Overrides are resolved in each service process. Defaults and policy names must
remain consistent with its controller annotations; unknown names fail explicitly.
No registration endpoint exists, so the former unused `register` policy is removed.

The common starter enforces these limits locally using Bucket4j and returns the
standard HTTP 429 body on exhaustion. Buckets are retained in memory until restart;
limits are not distributed across replicas. Gateway Redis limits are unchanged.
The servlet remote address is the client key: deployments behind a gateway/proxy
must establish trusted-proxy handling to avoid sharing one proxy IP budget; the
aspect does not parse untrusted forwarding headers. Config publishing and service
restart/rollout remain deployment steps; editing these files alone does not update
the Config Server Git backend or running services.

### Gene-service identity and P1 rollout

The Maven module is `backend/services/gene-service`, artifact/Eureka/Config Server
ID `gene-service`, application `GeneServiceApplication`, root Java package
`com.bioinformatics.geneservice`. Compose and Kubernetes use the same service ID,
port `8084`, `gene-service-config` and `gene-service-secret`; the gateway targets
`lb://gene-service`. No runtime `dashboard` alias is required by current callers.
Public `/api/**` and internal `/internal/v1/**` paths and Kafka topics are unchanged.
The fresh database baseline above supersedes the old migration histories. Database isolation into `gene_data`
is P7, not part of this rename. The `bio-dashboard` namespace/image prefix describes
the whole application and is not a stale service identity.

Publish all updated service files to the Config Server Git backend, deploy
audit/analytics consumers with explicit JSON event types first, then roll out the
header-free producer starter and gene-service identity consistently with gateway
routes, Feign targets, images, selectors and probes. Check independent startup,
API response parity and the correlation header/MDC across HTTP and Kafka.
Rollback consumers and producers as one release before restoring the former
module/runtime identity; do not mix the former migration chain with the fresh baselines.
The checked-in configuration is the source to publish; local untracked Gitea
data is not edited by this implementation.

Legacy data/history handoff is out of scope for every service. Exclusive audit-schema credentials remain
release gates: current environment-backed shared database credentials do not
demonstrate denial of audit access from producer services. Do not copy audit
credentials into producer configuration or move audit migrations into `gene_data`.

### ARCH-002 Database and Kafka Access Boundaries

Use separate database logins and least-privilege grants; service names or schema defaults are not an access-control
boundary. The target catalog migration login `gene_data_owner` is used by gene-service Flyway only. The runtime
`gene_service_svc` belongs to the `NOLOGIN` `gene_data_rw` group and is the only service runtime with catalog access.
Other services use their own schema credentials: `analytics_svc` → `analytics`, `import_svc` → `import_batch`,
`auth_svc` → `auth`, and `export_svc` → `export_data`. `audit_service_owner` runs audit migrations and
`audit_service_svc` accesses only `audit_log`. Revoke `PUBLIC` privileges and grant database `CONNECT` and schema
privileges explicitly. Do not give producers or common-starter an audit database credential. Initialize independent
fresh histories; never run audit migrations as gene-service migrations.

Provision Kafka ACLs/credentials for the minimum topic and consumer-group access needed by each deployed service:

| Service/component | Required Kafka access |
|-------------------|-----------------------|
| `gene-service` catalog outbox relay | Produce to `catalog.protein-entry.changed.v1` and `catalog.protein-ingestion.completed.v1`. |
| `analytics-service` | Consume `catalog.protein-ingestion.completed.v1` with its analytics consumer group; it does not consume `catalog.protein-entry.changed.v1`. |
| Audit-producing services using `common-starter` | Produce to the existing `audit.events.log` topic. |
| `audit-service` | Consume `audit.events.log` with the `audit-logger` group. |
| Other services | No catalog/audit topic permission unless a separately approved consumer or producer contract requires it. |

The checked-in local Compose/Kubernetes wiring supplies broker connectivity and topic initialization; it does not by
itself prove broker ACL isolation. Verify principal-level topic/group permissions and database access-denial tests
before claiming the P7/P9 isolation gates are complete. Keep catalog and audit data/schema ownership separate even
when they share a PostgreSQL cluster.

### Compose wiring for shared infrastructure

The root `.env.example` includes every `APP_RATE_LIMITER_*` override referenced by
these files. Copy the relevant additions into an existing local `.env`; Compose
passes that file to each business service. The `common-application-env` anchor
provides the limiter switch and `COMMON_KAFKA_BOOTSTRAP_SERVERS` (default:
`kafka:29092`, the Docker-internal listener) to gene-service, auth, analytics, import,
export and audit. Spring Kafka and topic initialization use the same broker address. Each service already
sets a distinct `SPRING_APPLICATION_NAME`, which identifies its shared audit events;
no duplicate service-local publisher implementation is needed.

All six services wait for `kafka-init-topics` to complete successfully, including
creation of `audit.events.log` with six partitions. Topic initialization fails
immediately if a creation command fails, rather than reporting false success.
Publishing remains asynchronous and best-effort; this startup dependency is not
a durable-delivery guarantee.

Optional `APP_AUDIT_POOL_CORE_SIZE`, `APP_AUDIT_POOL_MAX_SIZE`,
`APP_AUDIT_POOL_QUEUE_CAPACITY` and `APP_AUDIT_POOL_THREAD_NAME_PREFIX` overrides
are documented as comments in `.env.example`. Leave them unset to retain each
service's Config Server pool sizes/prefix. Uncommenting them in `.env` overrides
the corresponding setting for all six business services. Compose deliberately
uses the `prod` Spring profile for container network settings; the example's
`SPRING_PROFILES_ACTIVE=dev` is for locally run applications.

### Kubernetes wiring for shared infrastructure

All six business Deployments import
`devops/kubernetes/common/application-configmap.yaml`
(`bio-common-application-config`) in addition to `bio-common-config`.
It supplies `COMMON_KAFKA_BOOTSTRAP_SERVERS=kafka:29092` for the shared audit
publisher/consumer and `APP_RATE_LIMITER_ENABLED=true` for servlet throttling.
Spring Kafka and the topic Job use the same in-cluster listener; do not use
`kafka:9092`, whose broker metadata advertises `localhost:9092`.
Infrastructure workloads, including the reactive gateway, do not import the
business-service ConfigMap.

Each service ConfigMap sets its own `SPRING_APPLICATION_NAME`, which becomes the
audit event's source service. Audit pool settings and the complete named
rate-limit policies remain in the Config Server files above. Kubernetes does not
load the root `.env`: add `APP_RATE_LIMITER_*` or `APP_AUDIT_POOL_*` overrides to a
service's ConfigMap (or the shared application ConfigMap for a cross-service
override). Keep service-specific rate-limit endpoint lists in Config Server
rather than duplicating them in Kubernetes.

`devops/kubernetes/audit-service/` provides the Deployment, ClusterIP Service on
`8089`, ConfigMap and placeholder database Secret. It uses PostgreSQL
primary/replica routing, the `audit-logger` consumer group, manual acknowledgements,
Redis credentials from `redis-secret`, shared JWT configuration, health probes,
resource requests/limits and ephemeral logs, consistent with the other services.
Replace placeholder Secrets locally before deployment; never commit live values.
Publish the audit service configuration to Gitea before starting the pod.

Build the JAR and local image from the repository root, then load it into Minikube:

```bash
mvn -f ./backend/pom.xml -pl services/audit-service -am package -DskipTests
docker build -t bio-dashboard/audit-service:local \
  -f devops/docker/backend/services/audit-service/Dockerfile backend/services/audit-service
minikube image load bio-dashboard/audit-service:local
```

Kubernetes does not implement Compose's `depends_on`. With the existing namespace,
PostgreSQL primary/replica, Redis, Kafka, discovery and Config Server ready, provision
topics before rolling out any business service:

```bash
kubectl apply -f devops/kubernetes/common/
# On later runs, delete the immutable Job before re-applying it.
kubectl -n bio-dashboard delete job kafka-init-topics --ignore-not-found
kubectl apply -f devops/kubernetes/kafka-init-topics/
kubectl -n bio-dashboard wait --for=condition=complete job/kafka-init-topics --timeout=600s
kubectl apply -f devops/kubernetes/audit-service/
kubectl -n bio-dashboard rollout status deployment/audit-service --timeout=300s
```

Apply the updated manifests for auth, analytics, gene-service, import and export as
well. Updating an environment-backed ConfigMap does not restart existing pods:
after applying changes, explicitly roll out the six business Deployments to pick
them up. Check that the topic Job completed and `audit.events.log` exists with six
partitions before sending audited requests. Publication remains asynchronous and
best-effort, not a durable-delivery guarantee.

The existing servlet budgets remain per pod and use the immediate peer's IP;
requests behind the gateway/proxy can share that peer's budget unless trusted-proxy
handling is deliberately configured. Scaling replicas does not create a shared
servlet budget. The gateway's separate Redis-backed route limits retain their
existing Redis Secret wiring and behavior.

### `.env` additions

Add these to your existing `.env` file:

```bash
# ── Gitea ────────────────────────────────────────────────────────────────────
GITEA_DB_PASSWORD=gitea_secure_password
GITEA_HTTP_PORT=3000
GITEA_SSH_PORT=222

# Gitea config-repo access (create this user/token in Gitea UI first)
GITEA_CONFIG_USER=config-user
GITEA_CONFIG_PASSWORD=your-gitea-token-or-password

# ── Config Server ────────────────────────────────────────────────────────────
CONFIG_SERVER_PORT=8888
CONFIG_ENCRYPT_KEY=ChangeMeInProduction-32CharKey!!

# ── Backend Profile ──────────────────────────────────────────────────────────
SPRING_PROFILES_ACTIVE=dev
```