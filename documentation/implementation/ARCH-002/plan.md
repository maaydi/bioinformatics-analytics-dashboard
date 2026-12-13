# ARCH-002 — Implementation Plan (rev. 7)

> **Revision history**
>
> | Rev | Date       | Change                                                                                                                                                                  |
> |-----|------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
> | 1   | 2026-09-29 | First phased plan derived from `overview.md` and `analyse.md`                                                                                                           |
> | 2   | 2026-09-29 | Review against the Q1–Q7 answers and the codebase: schema `gene_data`, merge semantics, header-trust hardening in scope, phase re-ordering, 15 review findings (§1)     |
> | 3   | 2026-10-28 | Add pre-start dashboard → gene-service refactor and move audit package under common, preserving gene_data persistence ownership and migration history                  |
> | 4   | 2026-10-28 | Separate producer-side common audit instrumentation, existing Kafka transport, and audit-service-owned persistence/API/retention; exclude audit data from `gene_data` |
> | 5   | 2026-10-30 | Record completed shared audit producer migration and targeted Kafka verification; keep module rename, explicit auto-configuration, ownership/history and rollout gates open |
> | 6   | 2026-11-06 | Apply D1–D4 My Decision: `libs/gene-model-lib`, Feign chunk writes, Kafka-triggered API-backed analytics refresh and retained transactional outbox; remove analytics CQRS/backfill requirements |
> | 7   | 2026-11-06 | Implement P1 explicit feature configuration, optional infrastructure dependencies, header-free Kafka/correlation, producer opt-in and remaining gene-service rename wiring; retain deployment/history/parity acceptance gates |
> | 8   | 2026-11-10 | Complete P0 task 0.1: record confirmed Q1–Q8 resolutions and align ARCH-002 decisions D5, D7, D9, D11–D15 with D1–D4 |
> | 9   | 2026-11-10 | Complete P0 task 0.2: align overview acceptance criteria, decision summary and effort estimate with confirmed design |
> | 10  | 2026-11-10 | Complete P0 task 0.3: align domain model with gene_data ownership, catalog traceability/outbox, analytics refresh state, and schema roles |
> | 11  | 2026-11-10 | Complete P0 task 0.4: document catalog and audit event contracts, delivery semantics, ownership, and no-delete policy |
> | 12  | 2026-11-10 | Add P0 baseline capture aids, AC-7 and merge fixtures, approved module map and operator access boundaries; record runtime-dependent blockers |

---

## 1. Review findings (rev. 1 → rev. 4)

These historical findings informed the earlier revisions. Resolutions below incorporate the D1–D4 **My Decision**
notes; they are design resolutions, not claims that implementation is complete.

**Fresh-install override — 2026-11-16:** All services now use fresh databases and independent V1 migrations.
No historical records or Flyway histories are preserved, transferred, archived/purged or relocated. Gene-service's
old V2–V21 chain is removed, with current catalog structure folded into V1; analytics/export V2 is folded into V1.
Auth/import already have a single V1; audit V1 now includes its required pooled sequence. Old databases cannot use
the rewritten baselines. No running database or volume is reset by this change. Shared PostgreSQL remains the
approved current layout, with catalog in `public` until P7; physical database separation is not implemented here.
This override supersedes historical upgrade, data-transfer, history-relocation and V22 move-migration requirements.
Verification: 885 tests across 154 suites pass on an isolated clean reactor (zero failures/errors/skips);
reactor packaging passes and all six service JARs contain exactly one V1 migration. Details and remaining limits are in
the verification record below.

| ID  | Finding                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | Evidence                                                                      | Resolution                                                                                                                                                        |
|-----|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| F1  | Rev. 1 kept schema `dashboard`; the Q1 answer requires **`gene_data`** (the service will be renamed `gene-service`)                                                                                                                                                                                                                                                                                                                                                                    | Q1 answer; existing convention `export_data`                                  | Schema `gene_data` everywhere (§3.1); AC-2 updated in `overview.md`                                                                                              |
| F2 | `entry_version` is the UniProt source version, not a technical version | `domain-model.md`; `ProteinEntry.entry_version` | `revision BIGINT` drives catalog event ordering; analytics refreshes API aggregate results, not entry events |
| F3  | Rev. 1 removed catalog classes from `common-starter` in Phase 2, but import-service (`ProteinAggregateItemWriter`) and analytics-service (`AnalyticsProteinRepository extends ProteinEntryRepository`) still compile against them until they are migrated                                                                                                                                                                                                                              | C4, C5 in `overview.md`                                                       | Strangler order: gene-service gets its own copy in P4; the legacy package is `@Deprecated` and deleted only in **P8**, after P5 and P6                              |
| F4  | Rev. 1 Phase 3 ingestion endpoint wrote outbox rows that were only created in Phase 4                                                                                                                                                                                                                                                                                                                                                                                                  | Rev. 1 §3.2 vs §4.1                                                           | Outbox, merge service and internal API are delivered together in **P4** (provider side), before the import cutover in **P5**                                     |
| F5  | The Q3 answer is **merge** ("new data updates current"); rev. 1 left source precedence and empty-collection behaviour open                                                                                                                                                                                                                                                                                                                                                             | Q3, Q4 answers                                                                | Normative merge rules in §3.2: present-field last-writer-wins, additive collections, never delete, UniProt-version downgrade guard                               |
| F6  | The Q6 answer puts header hardening **in scope**. The code shows concrete weaknesses: (a) `JwtGatewayFilter.shouldNotFilter` uses `path::contains` on POST, so any POST path containing `auth/login` bypasses JWT validation **and** forwards client-supplied `X-User-*` headers; (b) inbound `X-User-*` are never stripped on bypassed routes; (c) every service authenticates from `X-User-*` via `GatewayUserAuthenticationFilter`, so any in-network caller can impersonate a user | `JwtGatewayFilter` l.85-89; `GatewayUserAuthenticationFilter` l.52-65         | New phase **P3** + AC-11 (§3.5)                                                                                                                                  |
| F7  | `SavedFilterClient` (import-service) calls the **public** `/api/saved-filters/{id}` and **forges** `X-User-Id` / `X-User-Role` headers                                                                                                                                                                                                                                                                                                                                                 | `SavedFilterClient` l.15-18                                                   | Replaced by `GET /internal/v1/saved-filters/{id}` with a service token carrying an `act` (actor) claim — P3                                                      |
| F8 | Historical dashboard Flyway history was in `public`; changing its schema would have required an upgrade strategy | Earlier dashboard configuration | Superseded by the all-service fresh-install decision: no history relocation or existing-database upgrade; P7 provisions `gene_data` directly on a fresh target |
| F9  | Disabling Kafka type headers globally (C11) would break the legacy `ViewRefreshRequestedEvent` consumer, which must keep running in shadow mode (Q7)                                                                                                                                                                                                                                                                                                                                   | `KafkaProducerConfig` l.46 `ADD_TYPE_INFO_HEADERS = true`                     | P1 binds the legacy consumer to an explicit default type **before** headers are disabled                                                                         |
| F10 | Shadow mode needs two comparable read paths | Q7 answer; D3 My Decision | Legacy views and API-backed aggregate tables coexist behind `analytics.read-model.source`; automated parity in P6 |
| F11 | The former CQRS design required an initial topic backfill | D3 My Decision supersedes CQRS | Initial population and recovery call the statistics API through the same refresh coordinator; no republish endpoint or protein projection |
| F12 | AC-5 "published within 5 s (p95)" is not achievable while a 570 k-entry ingestion backlog drains                                                                                                                                                                                                                                                                                                                                                                                       | D4 (≈ 570 k events per ingestion)                                             | AC-5 latency measured in steady state; bulk ingestion measured as backlog drain time (P9)                                                                        |
| F13 | Internal search must not be dispatched to the remote UniProt provider (REFACTOR-001 / REMOTE-001 `X-Data-Provider`), otherwise AC-7 compares against remote data                                                                                                                                                                                                                                                                                                                       | Provider dispatcher; `AppHeaders.DATA_PROVIDER`                               | `/internal/v1/protein-entries/search` always uses the local PostgreSQL catalog                                                                                   |
| F14 | Analytics local Flyway fallback incorrectly selected `auth` | `analytics-service/src/main/resources/application.yml` | Fixed during fresh-baseline implementation (2026-11-16): local fallback is `analytics`; 7.3 is complete |
| F15 | Shared search DTOs must retain public JSON compatibility without sharing persistence or internal implementation types | D1 My Decision | Reused `GeneSearchRequest` and cross-service contracts live in `libs/gene-model-lib`; service-specific/internal records stay local; additive changes and public JSON contract tests remain mandatory |
| F16 | The requested change is a module refactor (`backend/dashboard` → `backend/services/gene-service`), not only a config-only service-ID change. The existing dashboard audit package mixes producer instrumentation with persistence; the target separates these concerns. | `backend/dashboard/pom.xml`; `AuditAspect.java`; `AuditService.java`; `AuditLog.java`; `AuditLogRepository.java`; `AuditAsyncConfig.java`; migrations V13–V17 | P−1 inventories the data/history handoff; P1 moves only the annotation, AOP event creation, event contract and Kafka publisher to common-starter. The new audit-service consumes the existing topic and alone owns audit persistence, search and retention (Q8, AC-13, AC-14) |

---

## 2. Confirmed decisions (Q1–Q8)

| Question | Answer                                                                                         | Applied as                                                                                                                                                                                                                                  |
|----------|------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Q1       | Schema `gene_data` — the dashboard module/service will be moved and renamed `gene-service`    | P-1 plans the refactor; P1 moves the Maven module and runtime identity. Keep catalog schema `gene_data` and public/internal API paths stable; audit data is separately owned by audit-service (§3.1)                                         |
| Q2       | Stage B (physical cluster split) stays in ARCH-001 Phase 10                                  | Stage A only for catalog isolation; audit-service has its own schema owner and credentials (§3.1)                                                                                                                                           |
| Q3       | **Merge**: newer data updates existing data (light file first, detailed API later)             | Normative merge rules §3.2 — supersedes D11 "replace"                                                                                                                                                                                       |
| Q4       | No delete — only add or merge                                                                  | No delete endpoint, no tombstones; event types `CREATED` / `UPDATED` (`DELETED` reserved, unused)                                                                                                                                           |
| Q5 | Freshness depends on data size / hardware → configurable, default 60 s | `analytics.refresh.*` properties §3.6; default maximum scheduling delay 60 s, with API/refresh duration reported separately |
| Q6       | Header-trust hardening **in scope** (other services rely on it; traceability)                  | New phase P3 and AC-11; the `overview.md` non-goal is removed                                                                                                                                                                               |
| Q7       | Keep the legacy refresh in parallel until parity is proven                                     | Shadow mode with read switch (P6); legacy code removed in P8 only                                                                                                                                                                           |
| Q8       | Common-starter supplies shared AOP audit-event production; Kafka transports events; audit-service owns audit data and APIs | P−1/P1 define producer-only boundaries; audit-service alone owns its schema, migrations, persistence, APIs and retention. All services use fresh V1 baselines, without historical-row or Flyway-history handoff. |

### Confirmed My Decision overrides (D1–D4)

| Decision | Applied as |
|----------|------------|
| D1 — C, shared common-use DTOs; service-specific/internal types local | `backend/libs/gene-model-lib` (the backend's `libs` folder), not `dashboard-client` or `gene-service-client`; thin provider-owned DTO/Feign contracts only |
| D2 — A, Feign bulk upsert | Keep P4/P5: import-service parses/orchestrates and gene-service merges/persists each chunk |
| D3 — B, adapted to the existing end-of-import refresh | Kafka ingestion completion triggers analytics to call gene-service's statistics API and save aggregate results in analytics-owned refresh tables/views. No `protein_fact`, entry-event consumer or duplicated filter specification |
| D4 — OK, transactional outbox | Keep catalog outbox/relay, including reliable ingestion-completed publication. D5 entry-change events remain catalog contracts, but analytics does not consume them |

The D3 change intentionally trades live-query independence for owner-side aggregation: cached dashboard aggregates
remain readable during a gene-service outage, but refreshes and live filtered/compare queries require that service.
Q7's legacy refresh remains in parallel until parity sign-off; it is not the final cross-schema read path.

---

## 3. Normative design specification

These rules are the reference for implementation and tests. Any deviation must be recorded in `analyse.md` first.

### 3.1 Database ownership (Stage A)

| Object                         | Target                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
|--------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Catalog schema                 | Target `gene_data`: catalog tables, pooled sequences, FTS functions, `saved_filter`, `catalog_outbox`, `protein_ingestion` and independent gene-service Flyway history. Current fresh V1 creates catalog/saved-filter objects in `public`; P4/P7 work remains. **No audit tables, sequences or migrations.** |
| Audit schema                   | `audit_log` (the established ARCH-001 schema name), separate from `gene_data`; audit-service alone owns audit tables, indexes, Flyway history, persistence, search and retention. Confirm its database/cluster placement in P−1. |
| Group role                     | `gene_data_rw` (NOLOGIN): `USAGE` on `gene_data`, DML on tables, `USAGE`/`SELECT` on sequences, `EXECUTE` on functions                                                                                                                                                                                                                                                                                                                                                          |
| Migration role                 | `gene_data_owner` (LOGIN, used only by Flyway via `spring.flyway.user`): owns every `gene_data` object                                                                                                                                                                                                                                                                                                                                                                          |
| Runtime login                  | `gene_service_svc` (member of `gene_data_rw`; replace the transitional `dashboard_svc` at P7). No other service receives catalog privileges                                                                                                                                                                                                                                                                                                                                      |
| Audit roles                    | `audit_service_owner` (Flyway only) and `audit_service_svc` (runtime), scoped to the audit schema only; no producer, common-starter consumer or audit-service role receives `gene_data` privileges. |
| Other services                 | `analytics_svc` → `analytics`; `import_svc` → `import_batch`; `auth_svc` → `auth`; `export_svc` → `export_data`. No privilege on `gene_data` or the audit schema. |
| `public` schema                | `REVOKE ALL ON SCHEMA public FROM PUBLIC`; `REVOKE ALL ON DATABASE … FROM PUBLIC`; explicit per-role `CONNECT`                                                                                                                                                                                                                                                                                                                                                                  |
| Default privileges             | `ALTER DEFAULT PRIVILEGES FOR ROLE gene_data_owner IN SCHEMA gene_data GRANT … TO gene_data_rw`, so future tables are covered                                                                                                                                                                                                                                                                                                                                                   |
| Replica                        | Physical replication copies roles and grants; `gene_service_svc` is read-only there by nature                                                                                                                                                                                                                                                                                                                                                                                   |
| Hibernate                      | `hibernate.default_schema: gene_data` (same pattern as the other services)                                                                                                                                                                                                                                                                                                                                                                                                      |
| Flyway history (supersedes F8) | Fresh schema-local histories only. Do not relocate `public.flyway_schema_history`, baseline/repair an existing database or preserve removed audit versions for validation. |
| P7 schema initialization       | Initialize `gene_data` directly on a fresh database after P6 parity sign-off; update mappings, dependent queries and the baseline together. No V22 table move or historical upgrade path. |
| Removed obsolete objects       | Gene V1 does not create audit, auth, import-job, materialized-view or refresh-log objects. Analytics V1 owns its views and refresh log; the old create-then-drop migrations are removed. |

All-service persistence history (decision 2026-11-16): initialize empty service schemas from their independent V1 scripts.
There is no historical row transfer/archive/purge, Flyway-history relocation or old-version validation requirement.
Gene-service's old audit scripts are removed. Never run two services' migration chains against the same history.
Use fresh databases explicitly; the baseline reset does not delete live records or Docker volumes.

### 3.2 Merge semantics (Q3, Q4) — supersedes D11

| Element                         | Rule                                                                                                                                                                                                                                                                               |
|---------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Identity                        | `accession` (natural key); a new accession ⇒ `CREATED`                                                                                                                                                                                                                             |
| Scalar field present (non-null) | Overwrites the stored value (last writer wins — "new data updates current")                                                                                                                                                                                                        |
| Scalar field absent / `null`    | Stored value is kept (a light file never erases detailed data)                                                                                                                                                                                                                     |
| Staleness guard                 | If the incoming UniProt `entry_version` is present **and lower** than the stored one, the entry is a no-op counted as `stale`. Equal version ⇒ merge (enrichment of the same UniProt release)                                                                                      |
| Child collections               | **Additive**: each incoming child is matched by natural key; match ⇒ scalar merge rules; no match ⇒ insert. Absent or empty collection ⇒ no change. Nothing is ever deleted                                                                                                        |
| Natural keys                    | keyword: `keyword_id` (else normalized name) · GO term: `go_id` · cross reference: (`database`, `ref_id`) · host organism: `taxon_id` · feature: (`type`, `begin`, `end`, `description`) · comment: (`type`, text hash) · publication: PubMed ID, else DOI, else citation hash     |
| Material change detection | Merge compares before/after. Change ⇒ `revision = revision + 1`, `updated_at`, `last_ingestion_id`, one entry-change outbox event. No change ⇒ no entry write/event; ingestion completion still emits its marker |
| Idempotency                     | By construction: re-applying the same payload is a no-op. No request-level dedup table is needed. Chunk retries and job restarts are safe (AC-4)                                                                                                                                   |
| Concurrency                     | One transaction per chunk; existing rows loaded with `SELECT … FOR UPDATE` **ordered by accession** (deadlock-free); children fetched in batch (no N+1); new entries use the PERF-001 sequence / batch-insert path                                                                 |
| Delete                          | Not supported (Q4). No endpoint, no tombstone                                                                                                                                                                                                                                      |
| Traceability                    | `protein_entry`: `revision`, `created_at`, `updated_at`, `last_ingestion_id`. `protein_ingestion`: id, source service, source type (`FILE_DAT`, `FILE_TSV`, `UNIPROT_API`), initiating user, status, counters (`created`, `updated`, `unchanged`, `stale`, `rejected`), timestamps |

### 3.3 Internal API v1 (`gene-service`, never routed by the gateway)

| Method & path                                                   | Scope            | Purpose                                                                                                             |
|-----------------------------------------------------------------|------------------|---------------------------------------------------------------------------------------------------------------------|
| `POST /internal/v1/protein-ingestions/{ingestionId}/entries`    | `catalog:write`  | Merge one chunk; the first call registers the ingestion. Returns chunk counters and rejected items                  |
| `POST /internal/v1/protein-ingestions/{ingestionId}/completion` | `catalog:write`  | Idempotent; marks the ingestion completed, writes the completion outbox event, evicts gene-service caches after commit |
| `GET /internal/v1/protein-entries/{accession}`                  | `catalog:read`   | Single entry read (AC-8 probe; export-service later)                                                                |
| `POST /internal/v1/protein-entries/search` | `catalog:read` | Paged search on the **local** catalog only (F13); AC-7 reference counts |
| `POST /internal/v1/protein-entries/statistics` | `catalog:read` | Owner-side aggregate results for refresh, filtered analytics and compare; shared search criteria, local catalog only |
| `GET /internal/v1/saved-filters/{id}`                           | `catalog:read`   | Replaces the forged-header call (F7); ownership checked against the token `act.sub`                                 |

Rules: reused cross-service request/response records live in `backend/libs/gene-model-lib`; service-specific/internal
records remain in their service. Controllers do not implement the Feign interfaces;
errors use the platform error envelope; a request-body limit is configured for `/internal/**`; if Feign request
compression is enabled, gene-service must register a request-decompression filter (the servlet container does not
decompress request bodies).

The statistics endpoint computes every aggregate needed by existing KPI, distribution, filtered and compare
responses using gene-service's local `GeneSpecification`. Unfiltered criteria request the complete dashboard refresh
result. Compute each result in one consistent read transaction and return its generation timestamp and criteria
alongside the aggregate values; no catalog entities or per-protein snapshots cross this boundary. Provider/consumer
tests lock down field coverage and mapping to unchanged public response shapes.

### 3.4 Events

| Topic                                    | Key           | Policy            | Partitions | Payload                                                                                            |
|------------------------------------------|---------------|-------------------|-----------:|----------------------------------------------------------------------------------------------------|
| `catalog.protein-entry.changed.v1`       | `accession`   | `compact`         |          6 | Post-merge **state snapshot** of analytics-relevant fields (no raw sequence; length and mass only) |
| `catalog.protein-ingestion.completed.v1` | `ingestionId` | `delete` (7 days) |          3 | Ingestion id, source type, counters, completion time                                               |

Envelope: `eventId` (UUID), `eventType` (`CREATED` | `UPDATED` | `INGESTION_COMPLETED`), `schemaVersion`, `occurredAt`,
`aggregateVersion` (= `revision` for entry changes, F2; omitted for completion), `correlationId`, `actor`, `payload`.
JSON without type headers.
Entry-change consumers, if any, apply a version-guarded upsert (`incoming.revision > stored.revision`, or row absent).
Analytics does **not** consume entry-change snapshots: it consumes ingestion completion only, then reads committed
aggregate data via the statistics API. Completion has event type `INGESTION_COMPLETED` and no per-entry
`aggregateVersion`; its outbox row is committed with ingestion status/counters after all chunks succeed. Duplicate
completion calls create no additional marker. Ordering between the two topics is irrelevant to analytics correctness.

### 3.5 Trust model (Q6, D9) — new AC-11

| Layer                | Rule                                                                                                                                                                                                                                                      |
|----------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Gateway ingress      | Always strip inbound `X-User-*` (and any other internal header) **before** routing, on every route including public ones                                                                                                                                  |
| Public endpoints     | Exact `method + path` matching (no `contains`), declared in configuration                                                                                                                                                                                 |
| Routing              | `discovery.locator.enabled: false`; only explicit `/api/**` routes; explicit deny for `/internal/**` and `/{service-id}/**` ⇒ 404                                                                                                                         |
| Identity to services | The gateway relays the validated `Authorization` bearer token. Services authenticate with the resource server (`CommonSecurityConfig` / `JwtDecoderConfig`) and build `UserPrincipal` from claims. `X-User-*` become informational only, then are removed |
| Transition switch    | `app.security.header-auth.enabled` (`true` during the P3 rollout, `false` at P3 exit); removed in P8                                                                                                                                                      |
| Service-to-service   | Service JWT: `typ=service`, `sub=<service-id>`, `aud=<target-service>`, `scope`, short TTL (`app.jwt.service-token-expiry-seconds`, today 300 s). Optional `act.sub` = originating user when the call is made on behalf of a user (RFC 8693 actor claim)  |
| Issuance             | Preferred: auth-service client credentials (it already issues `typ=service` tokens). Interim: HMAC minting in `common-starter` (risk R8)                                                                                                                  |
| Traceability         | `X-Correlation-Id` generated at the gateway if absent and propagated (HTTP, Feign, Kafka headers, outbox rows); MDC keys `correlationId`, `userId`, `actor`, `serviceId`; audit events retain correlation ID, actor and source service as distinct fields; audit-service persists them |

### 3.6 Configuration properties

```yaml
# analytics-service
analytics:
  read-model:
    source: legacy                  # legacy | catalog-api (P6 switch)
  legacy-refresh:
    enabled: true                   # Q7 shadow mode; false after parity sign-off
  refresh:
    quiet-period: 15s               # coalesce ingestion-completed markers
    max-staleness: 60s              # Q5 default; max scheduling delay from oldest pending marker
    timeout: 10m                   # bound statistics fetch + local publication
    retry:
      max-attempts: 3
      initial-backoff: 1s

# gene-service
catalog:
  outbox:
    relay:
      enabled: true
      batch-size: 500
      poll-interval: 200ms
      max-attempts: 10
    retention: 7d                   # cleanup of published rows
  internal-api:
    max-chunk-size: 1000

# import-service
import:
  writer:
    mode: legacy-jpa                # legacy-jpa | catalog-api (P5 switch)
  catalog-client:
    service-id: gene-service        # target runtime identity after P1 (Q1)
    retry:
      max-attempts: 3
      initial-backoff: 1s
      multiplier: 2
```

Every group is bound to a `@ConfigurationProperties` record with `@Validated` constraints (for example
`quiet-period < max-staleness`, positive durations, `max-attempts ≥ 1`).

`max-staleness` bounds scheduling delay while the API is healthy, not total time to fresh data. API latency,
refresh duration and outages are measured separately; overdue refreshes raise alerts, never appear successful.

### 3.6.1 API-backed analytics refresh (D3 My Decision)

1. Consume the ingestion-completed marker and durably record its event/ingestion ID and pending refresh request
   before acknowledging Kafka. Coalesce pending markers with the configured quiet period and scheduling ceiling.
   Initial population and operator-requested rebuild use the same coordinator, without replaying entry events.
2. A single-flight coordinator calls the statistics API with a scoped service token and unfiltered criteria. Save
   returned aggregate rows in analytics-owned staging tables, then atomically replace the published aggregate set
   and refresh metadata in one local transaction. Local views may read these tables; no new view reads `gene_data`
   and no per-protein projection is introduced.
3. Keep the last complete aggregate set readable until replacement commits; evict only analytics-owned caches after
   publication. Persist source generation time, last successful refresh, pending/failed state and last error. API or
   storage failure leaves the prior set intact, logs/records failure and retries with bounded backoff; exhausted
   requests remain visibly failed and recoverable rather than being acknowledged as a successful refresh.
4. Serialize refresh publication across analytics instances. A marker arriving during a fetch remains pending for a
   subsequent fetch; completing the current request must not clear newer work. Persisted requests survive restarts;
   duplicate/out-of-order markers may coalesce safely because each fetch reads the current committed catalog.
5. Filtered/compare requests call the same owner-side statistics API with their requested criteria and map the results
   to existing public responses. They do not use a local `ProteinFactSpecification` or silently serve an unfiltered
   cache on API failure; return the platform-standard explicit upstream error.

### 3.7 Audit event flow and ownership (Q8)

```text
Service method annotated with @Auditable
  → common-starter AOP aspect creates an audit event
  → existing Kafka topic audit.events.log (asynchronous transport)
  → audit-service consumes and persists to its audit_log schema
  → audit-service exposes authorized search APIs and applies retention
```

- `common-starter` owns producer-side annotation, AOP interception, event construction and Kafka publishing only. It
  does not contain audit entities/repositories, search logic, retention jobs, audit Flyway migrations, or an audit
  datasource/credential. Producer services retain only their ordinary service database credentials.
- Kafka topic `audit.events.log` already exists and is reused; this plan does not create a replacement audit topic.
  Publishing is asynchronous and independent of audit-service availability. Delivery acknowledgement/retry and producer
  failure behavior must be explicit, bounded and tested; consumers must be idempotent by event ID.
- An event carries an event ID, action/target, outcome, occurred-at timestamp, actor identity/type, source service,
  correlation ID and allow-listed metadata. Actor, service identity and correlation ID are distinct. Do not publish
  secrets, raw request bodies or unbounded payloads.
- `audit-service` alone owns the `audit_log` schema, its tables/indexes/migrations, consumer and persistence, authorized
  paginated/search APIs, and configurable retention/cleanup. It must not access `gene_data`; producer services must not
  access the audit schema. The schema name remains `audit_log`; exact database/cluster placement and role grants are
  approved in P−1.
- All services use fresh V1 migrations, not historical rows or Flyway histories. Gene-service's old audit scripts
  are removed, not preserved or replayed. Existing databases are unsupported by the reset; provision an empty target.

---

## 4. Roadmap

```text
P-1 Pre-start refactor plan: dashboard → gene-service; audit ownership/history handoff
P0  Baseline & documentation alignment
P1  Platform groundwork, gene-service module refactor & common audit event producer
P2  gene-model-lib v1 contract module
P3  Trust-model hardening & service-to-service security         (Q6, D9)
P4  Catalog ownership in gene-service: merge, outbox, internal API (D2, D4, D5, Q3)
P5  Import cutover to the internal API                           (D2)
P6  API-backed analytics refresh, shadow mode & parity           (D3, Q5, Q7)
P7  Database isolation: gene_data schema, roles, grants          (D6, D7, Q1, Q2)
P8  Legacy removal & architecture enforcement                    (D8)
P9  Qualification, rollout & handover
```

| Phase | Depends on  | Primary ACs       | Estimate (eng-days) | Rollback                                                                              |
|-------|-------------|-------------------|--------------------:|---------------------------------------------------------------------------------------|
| P-1   | —           | —                 |                   2 | n/a                                                                                   |
| P0    | P-1         | —                 |                   2 | n/a                                                                                   |
| P1    | P0          | AC-5, AC-13       |                   8 | Restore the previous module path, artifact/service IDs and producer instrumentation from the release commit |
| P2    | P1          | AC-9              |                   3 | Unused module, no runtime effect                                                      |
| P3    | P2          | AC-8, AC-11       |                   6 | `app.security.header-auth.enabled=true`; restore previous gateway routes              |
| P4    | P2, P3      | AC-5, AC-12       |                   8 | `catalog.outbox.relay.enabled=false`; endpoints unused by callers                     |
| P5    | P4          | AC-3, AC-4, AC-10 |                   5 | `import.writer.mode=legacy-jpa`                                                       |
| P6    | P4, P5      | AC-6, AC-7        |                   8 | `analytics.read-model.source=legacy` (before P7 grant revocation)                      |
| P7    | P5, P6 exit | AC-2, AC-10       |                   5 | Re-grant script (kept until P9 exit); the schema move is metadata-only and reversible |
| P8    | P7          | AC-1              |                   3 | Git revert (no data impact)                                                           |
| P9    | P8          | AC-1 … AC-13      |                   4 | Per-phase switches above                                                              |
|       |             | **Total**         |            **≈ 54** | ≈ 8–10 weeks for 1–2 engineers                                                        |

> The estimate grows from the original 4–6 weeks because Q6 (header hardening), Q3 (merge instead of replace), and
> the pre-start/service refactor plus shared-audit migration were added to the scope.
> Rev. 6 retains this estimate provisionally; re-estimate P6 after inventorying the required API aggregate outputs.

## Status

- [ ] P-1 — Pre-start refactor plan
- [ ] P0 — Baseline & documentation alignment
- [ ] P1 — Platform groundwork (implementation delivered; release qualification/history/parity gates remain open)
- [x] P2 — `gene-model-lib` v1
- [ ] P3 — Trust-model hardening & S2S security
- [ ] P4 — Catalog ownership in gene-service
- [ ] P5 — Import cutover
- [ ] P6 — API-backed analytics refresh & parity
- [ ] P7 — Database isolation
- [ ] P8 — Legacy removal & enforcement
- [ ] P9 — Qualification & rollout
- [ ] Coverage ≥ 80 % (JaCoCo) measured and recorded in this plan or linked reports

**Decision update — 2026-11-06:** D1–D4 My Decision notes are incorporated in this plan and the companion
analysis/overview. This is a documentation update only; it does not close implementation phases or acceptance gates.
Earlier implementation status below is retained as a dated historical record.

**Current update — 2026-11-06:** Shared features now use explicit conditional auto-configuration without a common
component scan. Services declare their infrastructure dependencies, audit production explicitly opts in, and legacy
catalog registration is limited to gene/import/export/analytics. Both existing Kafka listeners bind their own event
types before header-free publishing; servlet/Feign/Kafka scopes propagate `X-Correlation-Id` and restore MDC.
The existing gene-service move is completed across leftover scripts, Compose references and gateway breaker IDs.
Public paths, migration files/history, database objects and Kafka topics are unchanged. Item 1.10 records the
clean-install history scope; retention and deployed authorization/route qualification remain open. Item 1.9 retains
the credential-denial, deployed-startup and missing P0 golden-file acceptance gates.
The verification record below summarizes local evidence without treating implementation as production acceptance.

**Historical update — 2026-10-30:** Item 1.8 is implemented against the existing
`backend/dashboard` module, ahead of the full planned P-1/P0/P1 sequence.
`common-starter` now produces audit events and dashboard no longer persists them;
audit-service Config Server profiles and an embedded-Kafka publisher-to-consumer
check are present. This is partial AC-13/AC-14 evidence, not phase acceptance.
The gene-service module/runtime rename has not occurred. Explicit feature
auto-configuration/opt-in, credential isolation, retention, historical-data
handoff and deployment qualification remain open; the rollout order below remains
the required acceptance gate.

**Verification record — 2026-12-11 (P2):**

- The targeted P2.3 serialization and service test runs reported 45 executions across gene-service, audit-service,
  analytics-service, import-service, export-service and serialization checks, with zero failures, errors or skips.
  `git diff --check` passed.
- `mvn -f backend/pom.xml -pl libs/gene-model-lib -am verify` and the matching compile-scope dependency-tree check
  passed. The focused `GeneModelContractSerializationTest` run passed 6 tests; source inventory confirmed unknown-field
  coverage for all 36 shared record types.
- Invoking the library POM without the reactor could not resolve the internal `shared-models` prerequisite because it
  was not installed locally. This is not a standalone-POM pass; the successful build was reactor-based.
- Module-specific JaCoCo coverage for `gene-model-lib` was not measured. Provider and WireMock consumer contract tests
  required by P4/P5 remain pending, as do the wider AC-9 and release qualification gates.

**Coverage tracking — 2026-12-11:**

| Component                                  | Target             | Current                                         | Status / remaining work                                      |
|--------------------------------------------|--------------------|-------------------------------------------------|--------------------------------------------------------------|
| `gene-model-lib` (shared contracts)         | ≥ 80 %              | Not measured                                    | P2 implemented; module-specific JaCoCo not configured        |
| `gene-service` (catalog, outbox)            | ≥ 80 %              | Not measured                                    | P1 groundwork complete; catalog/outbox work pending          |
| `import-service` (writer, ACL)               | ≥ 80 %              | Not measured                                    | Not started                                                   |
| `analytics-service` (API-backed refresh)     | ≥ 80 %              | Not measured                                    | Not started                                                   |
| `api-gateway` (trust filters)                | ≥ 80 %              | Not measured                                    | Not started                                                   |
| `common-starter` (auto-config, S2S, audit)   | ≥ 80 %              | 35.2 % lines / 28.3 % branches                  | Below target; audit-package subset is 99.2 % lines / 92.6 % branches |
| `audit-service` (consumer boundary)          | ≥ 75 % (ARCH-001)   | Not measured                                    | Embedded-Kafka contract check passed; storage/auth/retention qualification pending |

---

## 5. Detailed checklist

### P-1 — Pre-start refactor plan

**Goal:** agree the module-rename and audit-ownership boundaries before implementation; this phase changes documentation only.

- [x] -1.1 Inventory every reference to `backend/dashboard`, Maven artifact `dashboard`, Java package
  `com.bioinformatics.dashboard`, and runtime/config/deployment ID `dashboard` across Maven, source, tests, Config Server,
  gateway routes, Docker Compose, Kubernetes, scripts and documentation. Record the current build, test and API baselines.
- [x] -1.2 Confirm the target module path `backend/services/gene-service`, artifact/service ID `gene-service`, and Java
  root package `com.bioinformatics.geneservice`; list all files and config keys that will change, plus any stable aliases
  needed during rollout.
- [x] -1.3 Split the current dashboard audit package by responsibility. Move only `@Auditable`, the producer-side AOP
  aspect, audit event contract/context and Kafka publisher/configuration to `com.bioinformatics.common.audit` in
  `common-starter`; inventory annotations, callers and tests. Do not move `AuditLog`, repositories, search services,
  persistence configuration or retention code into common. Define common-owned validated producer settings independent
  of gene-service `AppProperties`.
  Implementation status: the producer split and caller/test migration are complete (1.8); settings now bind in
  `AuditPublisherProperties` independently of dashboard `AppProperties`. The complete pre-start inventory,
  settings-validation matrix and approval gate are not closed.
- [x] -1.4 Specify the existing `audit.events.log` topic contract, producer identity/context, delivery/retry and
  duplicate handling, audit-service consumer behavior, authorization for search APIs, retention rules, and audit
  database/schema placement. Audit-service alone runs audit migrations and connects to audit storage; producers and
  common-starter receive no audit database credentials.
- [x] -1.5 Decide historical continuity: all services use fresh databases and V1 migrations. No historical records,
  Flyway histories or old gene audit scripts are preserved or transferred. Keep the current shared PostgreSQL layout;
  catalog remains in `public` until the later API/isolation work. Do not point existing databases at the new baselines.
- [x] -1.6 Record invariants and cutover/rollback order: preserve public `/api/**` and internal `/internal/v1/**`
  contracts, target `gene_data` ownership, current table/sequence names, event topics and frontend behavior; migration
  histories reset under the fresh-install decision rather than being preserved. Change runtime IDs
  and deployment selectors together, with compatibility aliases only where the inventory proves they are needed.

**Exit:** approved reference map, ownership/configuration decisions, verification matrix and rollback sequence are recorded before P0 implementation work begins.

### P0 — Baseline & documentation alignment

**Goal:** freeze the public surface, measure the baseline, and align every spec document with Q1–Q8 and D1–D4 My Decision.

- [x] 0.1 `analyse.md`: record resolutions (Q1–Q8); amend D5 (`revision`), D7 (`gene_data`), D9 (+ trust model), D11
  (merge); add D12 (trust model), D13 (configurable freshness), D14 (gene-service refactor), and D15 (producer-side
  common audit instrumentation / Kafka / audit-service persistence boundary). Apply D1's `gene-model-lib` naming and
  local-type boundary, D2's chunk API, D3's API-backed refresh and D4's retained outbox.
- [x] 0.2 `overview.md`: AC-2 on `gene_data`; remove the `X-User-*` non-goal; add AC-11 (trust model), AC-12 (merge),
  AC-13 (gene-service refactor / common audit producer), and AC-14 (audit-service ownership and asynchronous flow);
  update the decision table and the estimate; AC-6 must exercise completion-triggered API fetch and atomic aggregate
  publication, not entry-event projection.
- [x] 0.3 `domain-model.md`: target catalog `gene_data` schema, `revision`, `last_ingestion_id`, `protein_ingestion`,
  `catalog_outbox`, analytics-owned aggregate refresh tables/metadata, roles and grants; explicitly exclude audit tables and audit credentials
  from gene-service ownership.
- [x] 0.4 Create `documentation/event-catalog.md` covering catalog and audit topics, event envelopes, actor/source-service/
  correlation context, payloads, ordering, delivery/retries, duplicates, and catalog no-delete rule.
- [ ] 0.5 Baseline: PERF-001 import fixture → processed / skipped counts, duration, chunk size, row counts per table.
  BLOCKED: no PERF-001 input or running import/database stack; see `baseline/README.md` and `baseline/catalog-row-counts.sql`.
- [ ] 0.6 Snapshot public responses for `/api/genes/**`, `/api/v1/analytics/**`, `/api/v1/admin/import/**`,
  `/api/saved-filters/**` (golden files). Route inventory exists at `baseline/api-snapshot-inventory.md`; response
  capture is blocked until services and a fixed database fixture are available.
- [x] 0.7 Build the AC-7 fixture set: ≥ 30 search combinations covering every filter field, full-text, empty result,
  pagination and sorting.
- [ ] 0.8 Record current KPI totals and MV refresh durations. BLOCKED: database unavailable; see `baseline/README.md`.
- [ ] 0.9 Merge fixtures: a light `.tsv` entry and a detailed `.dat` / API entry for the same accessions, plus a lower-
  `entry_version` file (staleness guard). Fixture inputs exist, but the current TSV parser cannot produce the light entry;
  run evidence is blocked pending a supported TSV mapping or approved fixture contract.
- [x] 0.10 Include the P-1 approved module/package/service-ID map in `analyse.md` and `overview.md`; update references
  to the former dashboard module without changing public API paths or the catalog schema.
- [x] 0.11 Update `documentation/project-structure.md` and operator/deployment documentation for the target module path,
  gene-service identity, new audit-service identity, Kafka permissions, and separate schema/credential ownership.

**Exit:** all documents consistent; baseline artifacts stored under `documentation/implementation/ARCH-002/baseline/`.

### P1 — Platform groundwork

**Goal:** decouple shared infrastructure and perform the approved module/audit refactor without changing externally observable behavior.

- [x] 1.1 `common-starter`: replace `@ComponentScan("com.bioinformatics.common")` with explicit
  `AutoConfiguration.imports` entries, each guarded by `@ConditionalOnClass` / `@ConditionalOnProperty`.
- [x] 1.2 Legacy catalog beans (`ProteinEntryService`, UniProt clients) are registered **only** where still needed,
  through an explicit temporary opt-in (`app.legacy-catalog.enabled`), not by scan.
- [x] 1.3 Mark heavy dependencies `<optional>true</optional>`; remove `spring-cloud-starter-gateway-server-webmvc` and
  the unused `spring-boot-starter-oauth2-client`; each service declares its own web / data / Kafka starters.
- [x] 1.4 Kafka (F9): bind the legacy `ViewRefreshRequestedEvent` listener to an explicit default value type, then set
  `ADD_TYPE_INFO_HEADERS=false`; remove `TRUSTED_PACKAGES=com.bioinformatics.*`.
- [x] 1.5 Correlation id: servlet filter + Feign interceptor + Kafka producer/consumer interceptors propagating
  `X-Correlation-Id`; MDC keys documented.
- [x] 1.6 Tests: auto-configuration context tests (each feature on/off), Kafka round-trip without `__TypeId__`,
  correlation propagation test.
- [x] 1.7 Refactor the Maven module from `backend/dashboard` to `backend/services/gene-service`; update the reactor
  module, artifact ID, parent path, application entry point and Java packages to `com.bioinformatics.geneservice`.
  Update Config Server names/profiles, `spring.application.name`, import-service Feign service ID, gateway `lb://`
  route, Compose/build scripts, Kubernetes resource/service selectors, probes, config/secret references and docs as
  one change. Preserve `/api/**`, `/internal/v1/**`, database/schema names, migration locations/history and Kafka
  contracts; retain a compatibility alias only when required by the P-1 inventory.
- [x] 1.8 Move only producer-side audit instrumentation to `com.bioinformatics.common.audit` in `common-starter`:
  annotation, aspect, event creation/context and Kafka publishing. Do not include an audit persistence service, entity,
  repository, search API, audit database config or retention job. Keep rate-limit code separate unless independently
  approved as common; do not bundle it into the audit ownership migration.
  Implemented 2026-10-30: annotation/aspect, context/filter, bounded async publisher/configuration, dashboard caller
  migration and removal of local audit persistence/executor. `AuditLogEvent` and audit enums are reused from
  `shared-models`; legacy migrations/rows are preserved and rate limiting stays local.
- [x] 1.9 Configure producer-side auto-configuration explicitly and opt-in for services that emit audit events; ensure
  it only requires Kafka and has no audit-persistence/JPA or audit-service runtime dependency. Verify AOP pointcuts, async
  publishing, actor/correlation/source-service propagation, and fail/retry policy. Run common-starter and gene-service
  tests, reactor tests, gateway route checks, Compose validation and Kubernetes manifest checks. Confirm producer
  services have no audit DB credentials and public API golden files remain unchanged.
  Implementation evidence: `AuditPublisherConfig` is explicitly imported and requires `app.audit.enabled=true`;
  pool settings are validated. A filtered-classpath context runs without JPA/JDBC/Flyway/Batch/Redis or servlet APIs.
  Tests exercise actual AOP, caller-context snapshot and logged queue/send failures; embedded Kafka reaches the real
  `AuditConsumer` with storage mocked and asserts header-free transport and consumer MDC. Source service, actor and
  correlation remain distinct. Full-reactor testing passed (883 tests, zero failures/errors/skips), followed by successful
  reactor packaging. Remaining release gates: publish the Config Server files, deployed independent startup,
  exclusive credential/access-denial proof and P0 public-response golden files (not available before this change).
- [x] 1.10 Update audit-service creation/integration in the ARCH-001 implementation plan: consume existing
  `audit.events.log`, persist to its own schema, provide authorized paginated/search APIs, and enforce configurable
  retention. Align its schema/migration baseline with the approved P−1 history and data handoff decision.
  Evidence: ARCH-001 Phase 8 now records the existing topic, exclusive ownership, independent V1 migration,
  consumer/configuration and authorized paginated POST search contract; POST is retained to preserve the existing
  public API, not replaced by a new GET endpoint. All services now use fresh V1 baselines: no legacy records or
  histories are preserved; the old gene audit scripts are removed. Retention implementation,
  deployed authorization/route qualification and verification that the target store is empty remain open. No
  historical rows or migrations were changed.

**Exit:** gene-service builds and starts under its new identity; producer instrumentation publishes audit events without
database access; audit-service ownership and integration are defined; all services start with unchanged public behavior
and golden files still match (AC-13, AC-14).

### P2 — `gene-model-lib` v1

**Goal:** a thin, versioned, persistence-free contract.

- [x] 2.1 Module `backend/libs/gene-model-lib` under the backend `libs` folder, packages
  `com.bioinformatics.gene.model.v1` (shared DTOs/Feign contracts) and
  `com.bioinformatics.gene.model.v1.event` (reference event schema). No service-specific parse models, internal
  implementation DTOs, JPA entities, repositories or auto-configuration.
- [x] 2.2 Dependencies: `jakarta.validation-api`, `jackson-annotations`, `spring-cloud-openfeign-core` (`provided`).
  Enforcer rule: no Spring Boot starter, JPA, Hibernate or Spring Data.
- [x] 2.3 Shared records: `ProteinEntryUpsert` is a new write contract, not a rename or replacement for read contract
  `ProteinDetailDto`. Keep `ProteinDetailDto`, `ProteinSummaryDto`, and read child DTO names unchanged; do not add a
  duplicate `ProteinEntrySummary`. The read child DTOs contain server-owned IDs, so upsert children use ID-free records
  (`ProteinFeatureUpsert`, `GoTermUpsert`, `CrossReferenceUpsert`, `HostOrganismUpsert`, `ProteinCommentUpsert`,
  `ProteinPublicationUpsert`); keywords remain strings. Move `GeneSearchRequest` from `common-starter` with its JSON
  shape unchanged. `PageResponse<T>` uses the existing `PagedResponse<T>` wire fields; `SavedFilter` replaces the
  `SavedFilterDto` contract with the same JSON fields. Add ingestion chunk/completion records, statistics request/result
  records covering all KPI, distribution, length/weight and compare aggregates, and the catalog event envelope and
  payload records. Service-only records remain local.
- [x] 2.4 All records annotated `@JsonIgnoreProperties(ignoreUnknown = true)`; nullable write fields documented as "absent =
  keep" (§3.2).
- [x] 2.5 Feign interfaces `ProteinIngestionClient`, `ProteinEntryClient`, `ProteinStatisticsClient`, `SavedFilterClient` with
  `@FeignClient(name = "${catalog.client.service-id:gene-service}", contextId = …)`; only `@GetMapping` / `@PostMapping` /
  `@PathVariable` / `@RequestBody` / `@RequestParam` (D10).
- [x] 2.6 `CatalogTopics` constants.
- [x] 2.7 Tests: tolerant-reader test per record (unknown field), JSON snapshot tests guarding additive-only evolution.

**Exit:** the module builds standalone; dependency tree verified; unit part of AC-9 green.

### P3 — Trust-model hardening & service-to-service security

**Goal:** no service trusts caller-supplied identity headers; `/internal/**` is private and scoped.

- [x] 3.1 Gateway: global pre-filter stripping inbound `X-User-*` and internal headers on **every** route (F6-b).
  Verified 2026-12-12: the filter removes `X-User-*`, `X-Internal-*` and `X-Service-*` case-insensitively before JWT
  processing. Gateway route tests cover public and protected requests, repeated headers, and preservation of
  JWT-derived identity, bearer authorization, `X-Correlation-Id` and `X-Data-Provider`.
- [x] 3.2 Gateway: replace `path::contains` with exact method + path matching for public endpoints (F6-a); regression
  test for `POST /api/genes/x/auth/login`.
  Verified 2026-12-12: anonymous `POST` is allowed only for the exact configured `/api/auth/login` and
  `/api/auth/refresh` paths. Regression tests reject the nested gene path, an extended login path, and non-`POST`
  access to a public path; query strings do not affect matching.
- [x] 3.3 Gateway: `discovery.locator.enabled: false`; explicit deny route for `/internal/**` and `/{service-id}/**` →
  404; relay `Authorization`.
  Verified 2026-12-12: discovery-generated routes are disabled; the highest-priority deny route and pre-JWT guard return
  404 for internal and non-API service-prefix paths regardless of bearer token. Private preflights are rejected before
  CORS, while `/api/**` and `/actuator/**` remain excluded; protected API routing continues to relay `Authorization`.
  Tests also confirm the API preflight keeps its existing 403 behavior in the gateway test context.
- [x] 3.4 Services: authenticate users from the relayed JWT (resource server); map claims to `UserPrincipal`;
  `GatewayUserAuthenticationFilter` active only while `app.security.header-auth.enabled=true`.
- [x] 3.5 Service tokens: extend auth-service to issue client-credentials tokens (`sub`, `aud`, `scope`, optional
  `act`); interim HMAC minting in `common-starter` behind a property (R8). A Feign `RequestInterceptor` attaches the
  token and caches it until shortly before expiry.
- [ ] 3.6 Gene-service `/internal/**` security chain: `typ=service` required; scopes per §3.3; user token ⇒ 403; no token ⇒
  401.
- [ ] 3.7 Migrate import-service `SavedFilterClient` (F7) to `GET /internal/v1/saved-filters/{id}` with `act.sub` =
  initiating admin; gene-service checks ownership / visibility against `act.sub`.
- [ ] 3.8 Traceability: `audit_log.correlation_id`, `audit_log.actor_service` (Flyway + `domain-model.md`); structured
  logs carry `correlationId`, `userId`, `actor`, `serviceId`.
- [ ] 3.9 Set `app.security.header-auth.enabled=false` in all services once every caller is migrated.
- [ ] 3.10 Tests: spoofed `X-User-Id` through the gateway is ignored; direct call with forged headers and no JWT ⇒ 401;
  AC-8 matrix (404 / 401 / 403 / 200); expired and wrong-audience service tokens rejected; frontend Playwright smoke
  unchanged.

**Exit:** AC-8 and AC-11 green; frontend unchanged.

### P4 — Catalog ownership in gene-service

**Goal:** gene-service owns the aggregate, its invariants and its event publication.

- [ ] 4.1 Copy catalog entities, repositories, specifications and services into gene-service feature packages
  (`com.bioinformatics.geneservice.catalog.{entity,repository,specification,service,web}`); restrict `@EntityScan` /
  `@EnableJpaRepositories` to gene-service catalog packages only. Mark
  `common.gene.*` `@Deprecated(forRemoval = true)` (removed in P8, F3).
- [ ] 4.2 Move the UniProt remote-provider code (`common.providers.uniprotkb.*`, `common.uniprot.*`) to
  `com.bioinformatics.geneservice.providers.uniprotkb`.
- [ ] 4.3 Flyway (still in `public`, qualified names): `revision BIGINT NOT NULL DEFAULT 0`, `created_at`, `updated_at`,
  `last_ingestion_id` on `protein_entry`; `protein_ingestion`; `catalog_outbox` (id, aggregate_type, aggregate_id,
  aggregate_version, event_type, topic, message_key, payload `JSONB`, correlation_id, occurred_at, published_at,
