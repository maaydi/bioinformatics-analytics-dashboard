# ARCH-002 — Implementation Plan (rev. 7)

> **Revision history**
>
> | Rev | Date       | Change                                                                                                                                                                                                                        |
> |-----|------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
> | 1   | 2026-09-29 | First phased plan derived from `overview.md` and `analyse.md`                                                                                                                                                                 |
> | 2   | 2026-09-29 | Review against the Q1–Q7 answers and the codebase: schema `gene_data`, merge semantics, header-trust hardening in scope, phase re-ordering, 15 review findings (§1)                                                           |
> | 3   | 2026-10-28 | Add pre-start dashboard → gene-service refactor and move audit package under common, preserving gene_data persistence ownership and migration history                                                                         |
> | 4   | 2026-10-28 | Separate producer-side common audit instrumentation, existing Kafka transport, and audit-service-owned persistence/API/retention; exclude audit data from `gene_data`                                                         |
> | 5   | 2026-10-30 | Record completed shared audit producer migration and targeted Kafka verification; keep module rename, explicit auto-configuration, ownership/history and rollout gates open                                                   |
> | 6   | 2026-11-06 | Apply D1–D4 My Decision: `libs/gene-model-lib`, Feign chunk writes, Kafka-triggered API-backed analytics refresh and retained transactional outbox; remove analytics CQRS/backfill requirements                               |
> | 7   | 2026-11-06 | Implement P1 explicit feature configuration, optional infrastructure dependencies, header-free Kafka/correlation, producer opt-in and remaining gene-service rename wiring; retain deployment/history/parity acceptance gates |
> | 8   | 2026-11-10 | Complete P0 task 0.1: record confirmed Q1–Q8 resolutions and align ARCH-002 decisions D5, D7, D9, D11–D15 with D1–D4                                                                                                          |
> | 9   | 2026-11-10 | Complete P0 task 0.2: align overview acceptance criteria, decision summary and effort estimate with confirmed design                                                                                                          |
> | 10  | 2026-11-10 | Complete P0 task 0.3: align domain model with gene_data ownership, catalog traceability/outbox, analytics refresh state, and schema roles                                                                                     |
> | 11  | 2026-11-10 | Complete P0 task 0.4: document catalog and audit event contracts, delivery semantics, ownership, and no-delete policy                                                                                                         |
> | 12  | 2026-11-10 | Add P0 baseline capture aids, AC-7 and merge fixtures, approved module map and operator access boundaries; record runtime-dependent blockers                                                                                  |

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

| ID  | Finding                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | Evidence                                                                                                                                                      | Resolution                                                                                                                                                                                                                                                                    |
|-----|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| F1  | Rev. 1 kept schema `dashboard`; the Q1 answer requires **`gene_data`** (the service will be renamed `gene-service`)                                                                                                                                                                                                                                                                                                                                                                    | Q1 answer; existing convention `export_data`                                                                                                                  | Schema `gene_data` everywhere (§3.1); AC-2 updated in `overview.md`                                                                                                                                                                                                           |
| F2  | `entry_version` is the UniProt source version, not a technical version                                                                                                                                                                                                                                                                                                                                                                                                                 | `domain-model.md`; `ProteinEntry.entry_version`                                                                                                               | `revision BIGINT` drives catalog event ordering; analytics refreshes API aggregate results, not entry events                                                                                                                                                                  |
| F3  | Rev. 1 removed catalog classes from `common-starter` in Phase 2, but import-service (`ProteinAggregateItemWriter`) and analytics-service (`AnalyticsProteinRepository extends ProteinEntryRepository`) still compile against them until they are migrated                                                                                                                                                                                                                              | C4, C5 in `overview.md`                                                                                                                                       | Strangler order: gene-service gets its own copy in P4; the legacy package is `@Deprecated` and deleted only in **P8**, after P5 and P6                                                                                                                                        |
| F4  | Rev. 1 Phase 3 ingestion endpoint wrote outbox rows that were only created in Phase 4                                                                                                                                                                                                                                                                                                                                                                                                  | Rev. 1 §3.2 vs §4.1                                                                                                                                           | Outbox, merge service and internal API are delivered together in **P4** (provider side), before the import cutover in **P5**                                                                                                                                                  |
| F5  | The Q3 answer is **merge** ("new data updates current"); rev. 1 left source precedence and empty-collection behaviour open                                                                                                                                                                                                                                                                                                                                                             | Q3, Q4 answers                                                                                                                                                | Normative merge rules in §3.2: present-field last-writer-wins, additive collections, never delete, UniProt-version downgrade guard                                                                                                                                            |
| F6  | The Q6 answer puts header hardening **in scope**. The code shows concrete weaknesses: (a) `JwtGatewayFilter.shouldNotFilter` uses `path::contains` on POST, so any POST path containing `auth/login` bypasses JWT validation **and** forwards client-supplied `X-User-*` headers; (b) inbound `X-User-*` are never stripped on bypassed routes; (c) every service authenticates from `X-User-*` via `GatewayUserAuthenticationFilter`, so any in-network caller can impersonate a user | `JwtGatewayFilter` l.85-89; `GatewayUserAuthenticationFilter` l.52-65                                                                                         | New phase **P3** + AC-11 (§3.5)                                                                                                                                                                                                                                               |
| F7  | `SavedFilterClient` (import-service) calls the **public** `/api/saved-filters/{id}` and **forges** `X-User-Id` / `X-User-Role` headers                                                                                                                                                                                                                                                                                                                                                 | `SavedFilterClient` l.15-18                                                                                                                                   | Replaced by `GET /internal/v1/saved-filters/{id}` with a service token carrying an `act` (actor) claim — P3                                                                                                                                                                   |
| F8  | Historical dashboard Flyway history was in `public`; changing its schema would have required an upgrade strategy                                                                                                                                                                                                                                                                                                                                                                       | Earlier dashboard configuration                                                                                                                               | Superseded by the all-service fresh-install decision: no history relocation or existing-database upgrade; P7 provisions `gene_data` directly on a fresh target                                                                                                                |
| F9  | Disabling Kafka type headers globally (C11) would break the legacy `ViewRefreshRequestedEvent` consumer, which must keep running in shadow mode (Q7)                                                                                                                                                                                                                                                                                                                                   | `KafkaProducerConfig` l.46 `ADD_TYPE_INFO_HEADERS = true`                                                                                                     | P1 binds the legacy consumer to an explicit default type **before** headers are disabled                                                                                                                                                                                      |
| F10 | Shadow mode needs two comparable read paths                                                                                                                                                                                                                                                                                                                                                                                                                                            | Q7 answer; D3 My Decision                                                                                                                                     | Legacy views and API-backed aggregate tables coexist behind `analytics.read-model.source`; automated parity in P6                                                                                                                                                             |
| F11 | The former CQRS design required an initial topic backfill                                                                                                                                                                                                                                                                                                                                                                                                                              | D3 My Decision supersedes CQRS                                                                                                                                | Initial population and recovery call the statistics API through the same refresh coordinator; no republish endpoint or protein projection                                                                                                                                     |
| F12 | AC-5 "published within 5 s (p95)" is not achievable while a 570 k-entry ingestion backlog drains                                                                                                                                                                                                                                                                                                                                                                                       | D4 (≈ 570 k events per ingestion)                                                                                                                             | AC-5 latency measured in steady state; bulk ingestion measured as backlog drain time (P9)                                                                                                                                                                                     |
| F13 | Internal search must not be dispatched to the remote UniProt provider (REFACTOR-001 / REMOTE-001 `X-Data-Provider`), otherwise AC-7 compares against remote data                                                                                                                                                                                                                                                                                                                       | Provider dispatcher; `AppHeaders.DATA_PROVIDER`                                                                                                               | `/internal/v1/protein-entries/search` always uses the local PostgreSQL catalog                                                                                                                                                                                                |
| F14 | Analytics local Flyway fallback incorrectly selected `auth`                                                                                                                                                                                                                                                                                                                                                                                                                            | `analytics-service/src/main/resources/application.yml`                                                                                                        | Fixed during fresh-baseline implementation (2026-11-16): local fallback is `analytics`; 7.3 is complete                                                                                                                                                                       |
| F15 | Shared search DTOs must retain public JSON compatibility without sharing persistence or internal implementation types                                                                                                                                                                                                                                                                                                                                                                  | D1 My Decision                                                                                                                                                | Reused `GeneSearchRequest` and cross-service contracts live in `libs/gene-model-lib`; service-specific/internal records stay local; additive changes and public JSON contract tests remain mandatory                                                                          |
| F16 | The requested change is a module refactor (`backend/dashboard` → `backend/services/gene-service`), not only a config-only service-ID change. The existing dashboard audit package mixes producer instrumentation with persistence; the target separates these concerns.                                                                                                                                                                                                                | `backend/dashboard/pom.xml`; `AuditAspect.java`; `AuditService.java`; `AuditLog.java`; `AuditLogRepository.java`; `AuditAsyncConfig.java`; migrations V13–V17 | P−1 inventories the data/history handoff; P1 moves only the annotation, AOP event creation, event contract and Kafka publisher to common-starter. The new audit-service consumes the existing topic and alone owns audit persistence, search and retention (Q8, AC-13, AC-14) |

---

## 2. Confirmed decisions (Q1–Q8)

| Question | Answer                                                                                                                     | Applied as                                                                                                                                                                                                       |
|----------|----------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Q1       | Schema `gene_data` — the dashboard module/service will be moved and renamed `gene-service`                                 | P-1 plans the refactor; P1 moves the Maven module and runtime identity. Keep catalog schema `gene_data` and public/internal API paths stable; audit data is separately owned by audit-service (§3.1)             |
| Q2       | Stage B (physical cluster split) stays in ARCH-001 Phase 10                                                                | Stage A only for catalog isolation; audit-service has its own schema owner and credentials (§3.1)                                                                                                                |
| Q3       | **Merge**: newer data updates existing data (light file first, detailed API later)                                         | Normative merge rules §3.2 — supersedes D11 "replace"                                                                                                                                                            |
| Q4       | No delete — only add or merge                                                                                              | No delete endpoint, no tombstones; event types `CREATED` / `UPDATED` (`DELETED` reserved, unused)                                                                                                                |
| Q5       | Freshness depends on data size / hardware → configurable, default 60 s                                                     | `analytics.refresh.*` properties §3.6; default maximum scheduling delay 60 s, with API/refresh duration reported separately                                                                                      |
| Q6       | Header-trust hardening **in scope** (other services rely on it; traceability)                                              | New phase P3 and AC-11; the `overview.md` non-goal is removed                                                                                                                                                    |
| Q7       | Keep the legacy refresh in parallel until parity is proven                                                                 | Shadow mode with read switch (P6); legacy code removed in P8 only                                                                                                                                                |
| Q8       | Common-starter supplies shared AOP audit-event production; Kafka transports events; audit-service owns audit data and APIs | P−1/P1 define producer-only boundaries; audit-service alone owns its schema, migrations, persistence, APIs and retention. All services use fresh V1 baselines, without historical-row or Flyway-history handoff. |

### Confirmed My Decision overrides (D1–D4)

| Decision                                                              | Applied as                                                                                                                                                                                                                         |
|-----------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| D1 — C, shared common-use DTOs; service-specific/internal types local | `backend/libs/gene-model-lib` (the backend's `libs` folder), not `dashboard-client` or `gene-service-client`; thin provider-owned DTO/Feign contracts only                                                                         |
| D2 — A, Feign bulk upsert                                             | Keep P4/P5: import-service parses/orchestrates and gene-service merges/persists each chunk                                                                                                                                         |
| D3 — B, adapted to the existing end-of-import refresh                 | Kafka ingestion completion triggers analytics to call gene-service's statistics API and save aggregate results in analytics-owned refresh tables/views. No `protein_fact`, entry-event consumer or duplicated filter specification |
| D4 — OK, transactional outbox                                         | Keep catalog outbox/relay, including reliable ingestion-completed publication. D5 entry-change events remain catalog contracts, but analytics does not consume them                                                                |

The D3 change intentionally trades live-query independence for owner-side aggregation: cached dashboard aggregates
remain readable during a gene-service outage, but refreshes and live filtered/compare queries require that service.
Q7's legacy refresh remains in parallel until parity sign-off; it is not the final cross-schema read path.

---

## 3. Normative design specification

These rules are the reference for implementation and tests. Any deviation must be recorded in `analyse.md` first.

### 3.1 Database ownership (Stage A)

| Object                         | Target                                                                                                                                                                                                                                                                                                       |
|--------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Catalog schema                 | Target `gene_data`: catalog tables, pooled sequences, FTS functions, `saved_filter`, `catalog_outbox`, `protein_ingestion` and independent gene-service Flyway history. Current fresh V1 creates catalog/saved-filter objects in `public`; P4/P7 work remains. **No audit tables, sequences or migrations.** |
| Audit schema                   | `audit_log` (the established ARCH-001 schema name), separate from `gene_data`; audit-service alone owns audit tables, indexes, Flyway history, persistence, search and retention. Confirm its database/cluster placement in P−1.                                                                             |
| Group role                     | `gene_data_rw` (NOLOGIN): `USAGE` on `gene_data`, DML on tables, `USAGE`/`SELECT` on sequences, `EXECUTE` on functions                                                                                                                                                                                       |
| Migration role                 | `gene_data_owner` (LOGIN, used only by Flyway via `spring.flyway.user`): owns every `gene_data` object                                                                                                                                                                                                       |
| Runtime login                  | `gene_service_svc` (member of `gene_data_rw`; replace the transitional `dashboard_svc` at P7). No other service receives catalog privileges                                                                                                                                                                  |
| Audit roles                    | `audit_service_owner` (Flyway only) and `audit_service_svc` (runtime), scoped to the audit schema only; no producer, common-starter consumer or audit-service role receives `gene_data` privileges.                                                                                                          |
| Other services                 | `analytics_svc` → `analytics`; `import_svc` → `import_batch`; `auth_svc` → `auth`; `export_svc` → `export_data`. No privilege on `gene_data` or the audit schema.                                                                                                                                            |
| `public` schema                | `REVOKE ALL ON SCHEMA public FROM PUBLIC`; `REVOKE ALL ON DATABASE … FROM PUBLIC`; explicit per-role `CONNECT`                                                                                                                                                                                               |
| Default privileges             | `ALTER DEFAULT PRIVILEGES FOR ROLE gene_data_owner IN SCHEMA gene_data GRANT … TO gene_data_rw`, so future tables are covered                                                                                                                                                                                |
| Replica                        | Physical replication copies roles and grants; `gene_service_svc` is read-only there by nature                                                                                                                                                                                                                |
| Hibernate                      | `hibernate.default_schema: gene_data` (same pattern as the other services)                                                                                                                                                                                                                                   |
| Flyway history (supersedes F8) | Fresh schema-local histories only. Do not relocate `public.flyway_schema_history`, baseline/repair an existing database or preserve removed audit versions for validation.                                                                                                                                   |
| P7 schema initialization       | Initialize `gene_data` directly on a fresh database after P6 parity sign-off; update mappings, dependent queries and the baseline together. No V22 table move or historical upgrade path.                                                                                                                    |
| Removed obsolete objects       | Gene V1 does not create audit, auth, import-job, materialized-view or refresh-log objects. Analytics V1 owns its views and refresh log; the old create-then-drop migrations are removed.                                                                                                                     |

All-service persistence history (decision 2026-11-16): initialize empty service schemas from their independent V1
scripts.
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
| Material change detection       | Merge compares before/after. Change ⇒ `revision = revision + 1`, `updated_at`, `last_ingestion_id`, one entry-change outbox event. No change ⇒ no entry write/event; ingestion completion still emits its marker                                                                   |
| Idempotency                     | By construction: re-applying the same payload is a no-op. No request-level dedup table is needed. Chunk retries and job restarts are safe (AC-4)                                                                                                                                   |
| Concurrency                     | One transaction per chunk; existing rows loaded with `SELECT … FOR UPDATE` **ordered by accession** (deadlock-free); children fetched in batch (no N+1); new entries use the PERF-001 sequence / batch-insert path                                                                 |
| Delete                          | Not supported (Q4). No endpoint, no tombstone                                                                                                                                                                                                                                      |
| Traceability                    | `protein_entry`: `revision`, `created_at`, `updated_at`, `last_ingestion_id`. `protein_ingestion`: id, source service, source type (`FILE_DAT`, `FILE_TSV`, `UNIPROT_API`), initiating user, status, counters (`created`, `updated`, `unchanged`, `stale`, `rejected`), timestamps |

### 3.3 Internal API v1 (`gene-service`, never routed by the gateway)

| Method & path                                                   | Scope           | Purpose                                                                                                                |
|-----------------------------------------------------------------|-----------------|------------------------------------------------------------------------------------------------------------------------|
| `POST /internal/v1/protein-ingestions/{ingestionId}/entries`    | `catalog:write` | Merge one chunk; the first call registers the ingestion. Returns chunk counters and rejected items                     |
| `POST /internal/v1/protein-ingestions/{ingestionId}/completion` | `catalog:write` | Idempotent; marks the ingestion completed, writes the completion outbox event, evicts gene-service caches after commit |
| `GET /internal/v1/protein-entries/{accession}`                  | `catalog:read`  | Single entry read (AC-8 probe; export-service later)                                                                   |
| `POST /internal/v1/protein-entries/search`                      | `catalog:read`  | Paged search on the **local** catalog only (F13); AC-7 reference counts                                                |
| `POST /internal/v1/protein-entries/statistics`                  | `catalog:read`  | Owner-side aggregate results for refresh, filtered analytics and compare; shared search criteria, local catalog only   |
| `GET /internal/v1/saved-filters/{id}`                           | `catalog:read`  | Replaces the forged-header call (F7); ownership checked against the token `act.sub`                                    |
| `POST /internal/v1/exports/gene-count`                         | `catalog:export-count` | Export row estimation; preserves the job's PostgreSQL or UniProt provider selection                                  |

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

| Layer                | Rule                                                                                                                                                                                                                                                                                   |
|----------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Gateway ingress      | Always strip inbound `X-User-*` (and any other internal header) **before** routing, on every route including public ones                                                                                                                                                               |
| Public endpoints     | Exact `method + path` matching (no `contains`), declared in configuration                                                                                                                                                                                                              |
| Routing              | `discovery.locator.enabled: false`; only explicit `/api/**` routes; explicit deny for `/internal/**` and `/{service-id}/**` ⇒ 404                                                                                                                                                      |
| Identity to services | The gateway relays the validated `Authorization` bearer token. Services authenticate with the resource server (`CommonSecurityConfig` / `JwtDecoderConfig`) and build `UserPrincipal` from claims. `X-User-*` become informational only, then are removed                              |
| Transition switch    | `app.security.header-auth.enabled` (`true` during the P3 rollout, `false` at P3 exit); removed in P8                                                                                                                                                                                   |
| Service-to-service   | Service JWT: `typ=service`, `sub=<service-id>`, `aud=<target-service>`, `scope`, short TTL (`app.jwt.service-token-expiry-seconds`, today 300 s). Optional `act.sub` = originating user when the call is made on behalf of a user (RFC 8693 actor claim)                               |
| Issuance             | Preferred: auth-service client credentials (it already issues `typ=service` tokens). Interim: HMAC minting in `common-starter` (risk R8)                                                                                                                                               |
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
      send-timeout: 30s             # per row; bounds the batch transaction
      max-attempts: 10
      initial-backoff: 1s           # doubles with each failure
      max-backoff: 1m
    retention: 7d                   # cleanup of published rows
    cleanup-interval: 1h
    metrics-interval: 15s           # backlog measurement for the metrics (task 4.11)
  internal-api:
    max-chunk-size: 1000
    max-request-size: 50MB          # any request body under /internal/**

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

| Phase | Depends on  | Primary ACs       | Estimate (eng-days) | Rollback                                                                                                    |
|-------|-------------|-------------------|--------------------:|-------------------------------------------------------------------------------------------------------------|
| P-1   | —           | —                 |                   2 | n/a                                                                                                         |
| P0    | P-1         | —                 |                   2 | n/a                                                                                                         |
| P1    | P0          | AC-5, AC-13       |                   8 | Restore the previous module path, artifact/service IDs and producer instrumentation from the release commit |
| P2    | P1          | AC-9              |                   3 | Unused module, no runtime effect                                                                            |
| P3    | P2          | AC-8, AC-11       |                   6 | `app.security.header-auth.enabled=true`; restore previous gateway routes                                    |
| P4    | P2, P3      | AC-5, AC-12       |                   8 | `catalog.outbox.relay.enabled=false`; endpoints unused by callers                                           |
| P5    | P4          | AC-3, AC-4, AC-10 |                   5 | `import.writer.mode=legacy-jpa`                                                                             |
| P6    | P4, P5      | AC-6, AC-7        |                   8 | `analytics.read-model.source=legacy` (before P7 grant revocation)                                           |
| P7    | P5, P6 exit | AC-2, AC-10       |                   5 | Re-grant script (kept until P9 exit); the schema move is metadata-only and reversible                       |
| P8    | P7          | AC-1              |                   3 | Git revert (no data impact)                                                                                 |
| P9    | P8          | AC-1 … AC-13      |                   4 | Per-phase switches above                                                                                    |
|       |             | **Total**         |            **≈ 54** | ≈ 8–10 weeks for 1–2 engineers                                                                              |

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

| Component                                  | Target            | Current                        | Status / remaining work                                                            |
|--------------------------------------------|-------------------|--------------------------------|------------------------------------------------------------------------------------|
| `gene-model-lib` (shared contracts)        | ≥ 80 %            | Not measured                   | P2 implemented; module-specific JaCoCo not configured                              |
| `gene-service` (whole service)  | ≥ 80 %            | 52.3 % lines (2026-12-24)      | Moved here from FIX-001. Most of the gap is the UniProt provider; catalog/outbox work pending |
| `import-service` (writer, ACL)             | ≥ 80 %            | Not measured                   | Not started                                                                        |
| `analytics-service` (API-backed refresh)   | ≥ 80 %            | Not measured                   | Not started                                                                        |
| `api-gateway` (trust filters)              | ≥ 80 %            | Not measured                   | Not started                                                                        |
| `common-starter` (auto-config, S2S, audit) | ≥ 80 %            | 35.2 % lines / 28.3 % branches | Below target; audit-package subset is 99.2 % lines / 92.6 % branches               |
| `audit-service` (consumer boundary)        | ≥ 75 % (ARCH-001) | Not measured                   | Embedded-Kafka contract check passed; storage/auth/retention qualification pending |

---

## 5. Detailed checklist

### P-1 — Pre-start refactor plan

**Goal:** agree the module-rename and audit-ownership boundaries before implementation; this phase changes documentation
only.

- [x] -1.1 Inventory every reference to `backend/dashboard`, Maven artifact `dashboard`, Java package
  `com.bioinformatics.dashboard`, and runtime/config/deployment ID `dashboard` across Maven, source, tests, Config
  Server,
  gateway routes, Docker Compose, Kubernetes, scripts and documentation. Record the current build, test and API
  baselines.
- [x] -1.2 Confirm the target module path `backend/services/gene-service`, artifact/service ID `gene-service`, and Java
  root package `com.bioinformatics.geneservice`; list all files and config keys that will change, plus any stable
  aliases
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

**Exit:** approved reference map, ownership/configuration decisions, verification matrix and rollback sequence are
recorded before P0 implementation work begins.

### P0 — Baseline & documentation alignment

**Goal:** freeze the public surface, measure the baseline, and align every spec document with Q1–Q8 and D1–D4 My
Decision.

- [x] 0.1 `analyse.md`: record resolutions (Q1–Q8); amend D5 (`revision`), D7 (`gene_data`), D9 (+ trust model), D11
  (merge); add D12 (trust model), D13 (configurable freshness), D14 (gene-service refactor), and D15 (producer-side
  common audit instrumentation / Kafka / audit-service persistence boundary). Apply D1's `gene-model-lib` naming and
  local-type boundary, D2's chunk API, D3's API-backed refresh and D4's retained outbox.
- [x] 0.2 `overview.md`: AC-2 on `gene_data`; remove the `X-User-*` non-goal; add AC-11 (trust model), AC-12 (merge),
  AC-13 (gene-service refactor / common audit producer), and AC-14 (audit-service ownership and asynchronous flow);
  update the decision table and the estimate; AC-6 must exercise completion-triggered API fetch and atomic aggregate
  publication, not entry-event projection.
- [x] 0.3 `domain-model.md`: target catalog `gene_data` schema, `revision`, `last_ingestion_id`, `protein_ingestion`,
  `catalog_outbox`, analytics-owned aggregate refresh tables/metadata, roles and grants; explicitly exclude audit tables
  and audit credentials
  from gene-service ownership.
- [x] 0.4 Create `documentation/event-catalog.md` covering catalog and audit topics, event envelopes,
  actor/source-service/
  correlation context, payloads, ordering, delivery/retries, duplicates, and catalog no-delete rule.
- [ ] 0.5 Baseline: PERF-001 import fixture → processed / skipped counts, duration, chunk size, row counts per table.
  BLOCKED: no PERF-001 input or running import/database stack; see `baseline/README.md` and
  `baseline/catalog-row-counts.sql`.
- [ ] 0.6 Snapshot public responses for `/api/genes/**`, `/api/v1/analytics/**`, `/api/v1/admin/import/**`,
  `/api/saved-filters/**` (golden files). Route inventory exists at `baseline/api-snapshot-inventory.md`; response
  capture is blocked until services and a fixed database fixture are available.
- [x] 0.7 Build the AC-7 fixture set: ≥ 30 search combinations covering every filter field, full-text, empty result,
  pagination and sorting.
- [ ] 0.8 Record current KPI totals and MV refresh durations. BLOCKED: database unavailable; see `baseline/README.md`.
- [ ] 0.9 Merge fixtures: a light `.tsv` entry and a detailed `.dat` / API entry for the same accessions, plus a lower-
  `entry_version` file (staleness guard). TSV import was removed on 2026-12-23 (FIX-001 task 2.3), so the light
  entry needs another input, for example an API entry with few fields. Run evidence is blocked until that is chosen.
- [x] 0.10 Include the P-1 approved module/package/service-ID map in `analyse.md` and `overview.md`; update references
  to the former dashboard module without changing public API paths or the catalog schema.
- [x] 0.11 Update `documentation/project-structure.md` and operator/deployment documentation for the target module path,
  gene-service identity, new audit-service identity, Kafka permissions, and separate schema/credential ownership.

**Exit:** all documents consistent; baseline artifacts stored under `documentation/implementation/ARCH-002/baseline/`.

### P1 — Platform groundwork

**Goal:** decouple shared infrastructure and perform the approved module/audit refactor without changing externally
observable behavior.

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
  it only requires Kafka and has no audit-persistence/JPA or audit-service runtime dependency. Verify AOP pointcuts,
  async
  publishing, actor/correlation/source-service propagation, and fail/retry policy. Run common-starter and gene-service
  tests, reactor tests, gateway route checks, Compose validation and Kubernetes manifest checks. Confirm producer
  services have no audit DB credentials and public API golden files remain unchanged.
  Implementation evidence: `AuditPublisherConfig` is explicitly imported and requires `app.audit.enabled=true`;
  pool settings are validated. A filtered-classpath context runs without JPA/JDBC/Flyway/Batch/Redis or servlet APIs.
  Tests exercise actual AOP, caller-context snapshot and logged queue/send failures; embedded Kafka reaches the real
  `AuditConsumer` with storage mocked and asserts header-free transport and consumer MDC. Source service, actor and
  correlation remain distinct. Full-reactor testing passed (883 tests, zero failures/errors/skips), followed by
  successful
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
- [x] 2.4 All records annotated `@JsonIgnoreProperties(ignoreUnknown = true)`; nullable write fields documented as
  "absent =
  keep" (§3.2).
- [x] 2.5 Feign interfaces `ProteinIngestionClient`, `ProteinEntryClient`, `ProteinStatisticsClient`,
  `SavedFilterClient` with
  `@FeignClient(name = "${catalog.client.service-id:gene-service}", contextId = …)`; only `@GetMapping` /
  `@PostMapping` /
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
  The token and correlation interceptors coexist. The token interceptor uses Feign's named target for the audience
  because the internal request path is still relative when the interceptors run.
  Auth-service authenticates registered clients with HTTP Basic and takes the audience and scopes from the
  registration. An optional validated user access token supplies `act.sub`. The interim minter and decoder use
  the same HMAC algorithm selection for 32-, 48-, and 64-byte keys.
- [x] 3.6 Gene-service `/internal/**` security chain: `typ=service` required; scopes per §3.3; user token ⇒ 403; no
  token ⇒ 401. The security integration test uses test handlers at the planned ingestion `entries` and `completion`
  routes.
  Each handler accepts a `catalog:write` service token and rejects a `catalog:read`-only service token.
- [x] 3.7 Migrate import-service `SavedFilterClient` (F7) to `GET /internal/v1/saved-filters/{id}` with `act.sub` =
  initiating admin; gene-service checks ownership / visibility against `act.sub`.
  Import-service explicitly registers the shared `SavedFilterClient`; its startup test checks that exactly one
  client bean is available.
  Request-thread lookups use the authenticated `UserPrincipal`; the batch step uses the persisted initiator to
  populate `act.sub` for its lookup, including after a restart.
- [x] 3.8 Traceability: `audit_log.correlation_id`, `audit_log.source_service` (Flyway + `domain-model.md`); structured
  logs carry `correlationId`, `userId`, `actor`, `serviceId`. The gateway assigns a correlation ID at ingress if
  needed and returns it even on rejected requests. Gateway Reactor context carries the logging fields across
  thread switches. Delegated calls use `act.sub` for the user and actor; services acting on their own have an actor
  but no user ID.
- [x] 3.9 Set `app.security.header-auth.enabled=false` in all services once every caller is migrated.
  Export row estimation uses the internal count endpoint with a scoped service token and the persisted initiator
  in `act.sub`; provider selection and the public count endpoint are unchanged.
- [x] 3.10 Tests: spoofed `X-User-Id` through the gateway is ignored; direct call with forged headers and no JWT ⇒ 401;
  AC-8 matrix (404 / 401 / 403 / 200); expired and wrong-audience service tokens rejected; frontend Playwright smoke
  unchanged.
  P3 exercises the live internal export count endpoint for the direct-call status checks. The exact AC-8
  single-entry probe is delivered with the internal catalog controllers in 4.6.

**Exit:** AC-8 and AC-11 green; frontend unchanged.

### P4 — Catalog ownership in gene-service

**Goal:** gene-service owns the aggregate, its invariants and its event publication.

- [x] 4.1 Copy catalog entities, repositories, specifications and services into gene-service feature packages
  (`com.bioinformatics.geneservice.catalog.{entity,repository,specification,service,web}`); restrict `@EntityScan` /
  `@EnableJpaRepositories` to gene-service catalog packages only. Mark
  `common.gene.*` `@Deprecated(forRemoval = true)` (removed in P8, F3).
- [x] 4.2 Move the UniProt remote-provider code (`common.providers.uniprotkb.*`, `common.uniprot.*`) to
  `com.bioinformatics.geneservice.providers.uniprotkb`. Gene-service excludes the legacy UniProt
  auto-configuration; services that still use the shared provider keep their opt-in.
- [x] 4.3 Flyway (still in `public`, qualified names): `revision BIGINT NOT NULL DEFAULT 0`, `created_at`, `updated_at`,
  `last_ingestion_id` on `protein_entry`; `protein_ingestion`; `catalog_outbox` (id, aggregate_type, aggregate_id,
  aggregate_version, event_type, topic, message_key, payload `JSONB`, correlation_id, occurred_at, published_at,
  attempts, last_error) with a partial index on unpublished rows.
  The fresh-database migration test verifies gene-service reaches V2 while sibling service histories remain at V1.
- [x] 4.4 `ProteinMergeService` implementing §3.2, backed by a pure `ProteinMergePolicy` (no I/O) that is fully
  unit-testable. Coalesce same-key children within a payload before change detection, retaining the last non-null
  field in collection encounter order. Resolve shared keywords and GO terms by catalog-wide natural key before inserting new rows.
- [x] 4.5 `ProteinIngestionService`: chunk transaction = lock ordered by accession → merge → batch write → outbox rows
  (JDBC batch) → counters. Details:
  - Items that the tables would refuse are rejected one by one before the first write (`ProteinUpsertValidator`). The
    values required for a new protein are not required for a stored one (§3.2).
  - An accession that occurs more than once in a chunk gets one revision and one event. Every item is still counted.
  - New keywords and GO terms are inserted in name order with `ON CONFLICT DO NOTHING` and read back
    (`SharedTermResolver`), so that parallel chunks can add the same term.
  - The ledger row is registered with `ON CONFLICT DO NOTHING`, and its counters are added in SQL.
  - `upsertChunk` takes a `CatalogActor`: it fills `actor` in every event, and `source_service` and `initiated_by` in
    the ledger. Task 4.6 must build it from the service token (`sub`, `act.sub`).
  - The GO evidence code (`GoTermUpsert.evidenceCode`) is stored on the link between protein and term. It follows the
    scalar rules of §3.2: a new code is a material change, an absent one keeps the stored code (FIX-001 AC-17).
  - Child collections are loaded with one query each, whatever the chunk size or `default_batch_fetch_size`.

  Verified: 57 targeted tests (13 service, 26 validator, 18 integration on Testcontainers PostgreSQL) and
  the full backend suite (gene-service: 413 tests) pass, without failures, errors or skips.
- [x] 4.6 Thin internal controllers per §3.3; Bean Validation per `validation-rules.md`; max chunk size; errors in the
  platform envelope. Details:
  - `catalog.web` has the chunk, single-entry and search endpoints. The completion endpoint is task 4.9 and the
    statistics endpoint is task 4.10.
  - The actor comes from the service token: `act.sub` is the user; without it, the service is its own actor.
  - An entry that breaks the Bean Validation rules of `ProteinEntryUpsert` is a rejected item, not a `400` for the
    chunk. A wrong `sourceType`, an empty chunk or malformed JSON is a `400`.
  - A chunk over `max-chunk-size` or a body over `max-request-size` is a `413`. The body limit covers `/internal/**`,
    also for chunked transfer. No request decompression filter: Feign compression is not enabled.
  - Reads use the local catalog without the Redis cache (`ProteinCatalogQueryService`), so they show the chunks of a
    running import. The public API uses the same service behind its cache.
  - The endpoints have no rate limit, because one import sends many chunks from the same address.
  - `401` and `403` of the internal chain now have the error envelope too.
  - Shared changes, which also affect the public APIs: malformed JSON and a missing query parameter return `400`
    instead of `500` (two rows of GAP-19), a constraint on a controller parameter names the parameter, and a
    PostgreSQL search without `page` or `size` uses 0 and 50 instead of failing with `500`.

  Verified: the full backend suite passes on 2026-12-31 (gene-service: 428 tests, of which 16 call the new endpoints
  over HTTP on Testcontainers PostgreSQL), without failures, errors or skips. Coverage was not measured.
- [x] 4.7 Outbox relay: `FOR UPDATE SKIP LOCKED` batches ordered by `id`; publish; set `published_at` after broker
  acknowledgement; bounded retries with backoff; poison rows flagged; cleanup job driven by `catalog.outbox.retention`.
  `SKIP LOCKED` makes multiple instances safe without an extra distributed lock. Details:
  - `CatalogOutboxRelay` handles one batch per transaction, `CatalogEventPublisher` sends it, and
    `CatalogOutboxCleanup` deletes old rows. `CatalogOutboxConfig` schedules them. `relay.enabled=false` stops only
    the relay.
  - `SKIP LOCKED` alone does not keep the order per key (D5): two instances could publish two revisions of a protein in
    the wrong order. A row therefore waits while an older row of the same aggregate is waiting.
  - V3 adds `next_attempt_at` (backoff) and `failed_at` (poison row) to `catalog_outbox`.
  - Only a failure caused by the row counts as an attempt, for example a message over 1 MB. When Kafka, a topic or the
    access rights are the problem, the relay waits and the rows stay as they are. Otherwise an outage of about four
    minutes would flag good rows.
  - A poison row does not hold up newer rows of the same protein, because each event has the full state. It is never
    deleted. The runbook to handle it is task 9.7.
  - The relay has its own producer: the shared one would encode the stored JSON twice.
  - The batch query avoids two slow plans that PostgreSQL picks during a bulk import, when its statistics are out of
    date. At first nothing was published for 40 s after a bulk insert.

  Verified on 2026-12-31: the full backend suite passes (gene-service: 461 tests, 33 of them new), without failures, errors or skips.
  Measured once with an embedded broker and PostgreSQL in a container on a developer machine, with events of about
  1 KB: 95 % of the events published within 0.5 s without a backlog, and a backlog of 200,000 rows gone in 23 s. The
  load test is not in the repository, and an automated test covers only one of the two slow plans. The AC-5 and
  backlog measurements of P9 remain open. Coverage was not measured.
- [x] 4.8 Topic provisioning (`NewTopic` beans or init script) per §3.4. Details:
  - The existing init scripts create both topics: `kafka-init-topics` in `docker-compose.yml` and the Kubernetes job.
    No `NewTopic` beans, so that all topics stay in one place per environment and gene-service needs no right to
    create topics.
  - A line of the Kubernetes `topics.txt` can now end with topic settings, for example `cleanup.policy=compact`.
  - The scripts do not change a topic that already exists. The brokers also create missing topics automatically, with
    one partition and without compaction. If the relay published before the script ran, delete the topic and run the
    script again.
  - The replication factor is 1, as for the other topics. Production sizing is out of scope (`analyse.md` §4).

  Verified on 2026-12-31: both scripts were run twice against temporary Kafka 7.6.0 brokers. Both give the
  partitions and policies of §3.4, and the second run changes nothing. The full Compose stack and the Kubernetes job
  itself were not started. No automated test covers the scripts.
- [x] 4.9 Completion endpoint: idempotent; evicts **gene-service's own** cache names (CACHE-001) after commit (C10).
  Details:
  - `ProteinIngestionCompletionService` locks the ledger row and saves the status, the completion time and one
    `INGESTION_COMPLETED` outbox row in one transaction. A repeated or parallel call returns the same result and
    writes no second event.
  - After the commit, `CatalogCacheEvictor` clears `geneList`, `geneSearch` and `geneDetail`. The `*-kb` caches hold
    UniProt results and are kept. `CatalogCacheEvictionConsumer` uses the same class and stays for the legacy writer.
  - When Redis fails, the answer is `503`, although the ingestion is completed. Every call clears the caches, so the
    caller must retry this call too, as in task 5.3.
  - A chunk for a completed ingestion is a `409` and is rolled back. Otherwise its changes would be missing in the
    counters of the event, and nothing would refresh the analytics or the caches.
  - An ingestion without any chunk is unknown to gene-service, so its completion is a `404`. Task 5.6 must not send the
    call when the job sent no chunk.

  Verified on 2026-12-31: gene-service passes (472 tests, 11 of them new), as do the other backend modules, except for
  one import-service test that is not stable: `listImportJobs_resultsOrderedByCreatedAtDescending` failed in 2 of 3
  runs. `ImportJob.onCreate` replaces the creation times that the test sets, so both jobs can get the same time. This
  task does not change import-service. No test sends the completion event through the relay to a real broker. Coverage
  was not measured.
- [x] 4.10 Statistics API (D3): compute all required aggregate results in a consistent local-catalog read transaction,
  reuse `GeneSpecification`, support unfiltered refresh and filtered/compare criteria, include generation metadata.
  No remote UniProt dispatch, protein snapshot backfill or republish endpoint. Details:
  - `ProteinStatisticsService` runs six queries of `ProteinStatisticsRepository` in one `REPEATABLE READ` transaction.
    A chunk committed during the call is in none of the results. `generatedAt` is the start of that transaction. The
    reviewed ratio and the compare block are derived from the KPIs, histogram and evidence levels.
  - The transaction is not read-only in Spring: `RoutingDataSourceConfig` sends read-only transactions to the replica,
    which can lag behind the completion event that analytics reacts to. `SET TRANSACTION READ ONLY` still makes
    PostgreSQL refuse writes.
  - The values follow the legacy views (`analytics.mv_*`): averages rounded half away from zero, evidence labels, and
    an inclusive `rangeMax` (`bucket * 100 - 1`). The legacy filtered histogram returns `bucket * 100`; task 6.1 must
    choose one of the two for the public responses. Ties in the organism and keyword lists are ordered by name.
  - A protein without a molecular weight is left out of the length-weight pairs. The legacy query failed on it.
  - `ProteinStatisticsRequest.dashboard()` asks for 50 organisms and 100 keywords. The P6 refresh must ask for 200 and
    500, the maxima of the public endpoints, or it cannot serve larger limits.
  - The endpoint computes every aggregate on each call, also when analytics needs one chart. It has no cache and no
    statement timeout.

  Verified on 2026-12-31: the full backend suite passes (gene-service: 483 tests, 11 of them new), without failures,
  errors or skips. One test compares the unfiltered result with the SQL of the legacy views on the same database; one
  commits a chunk between two queries of a call, and fails when the isolation is `READ COMMITTED`. No test calls the
  endpoint through the Feign client, and nothing was measured on a large catalog. Coverage was not measured.
- [x] 4.11 Metrics: outbox backlog size, oldest unpublished age, publish rate / failures, merge counters. Details:
  - `CatalogMetrics` registers the Micrometer meters; their list is in `services/gene-service.md`. Backlog and oldest
    age count the rows waiting to be published, retries included. Poison rows have their own gauge, otherwise one of
    them would make the age grow until someone handles it.
  - `CatalogOutboxMonitor` sets the three gauges every `catalog.outbox.metrics-interval` (new, 15 s), with one query,
    on every instance and also where the relay is disabled. A scrape does not query the database. While the database
    cannot be read, the gauges are `NaN`, not the last value.
  - Counters: published rows and the delay from the event to the acknowledgement per topic (the AC-5 p95, as a
    histogram), rows refused because of their content (`retry` or `poison`), relay pauses for an unavailable broker or
    database, and chunk items per source type and merge outcome. They count when the transaction commits, so a
    rolled-back batch or chunk is not counted twice.
  - No Prometheus registry is configured, and `/actuator/metrics` needs authentication on gene-service. Exporting the
    meters and the alerts on them stays task 9.6.

  Verified on 2026-12-31: the full backend suite passes (gene-service: 490 tests, 7 of them new), without failures,
  errors or skips. The gauges are checked against rows in PostgreSQL, the counters with a real broker, including a
  batch that is rolled back and sent again. The query time of the monitor on a large backlog was not measured.
  Coverage was not measured.
- [ ] 4.12 Tests: merge policy matrix (enrichment, absent fields, empty collections, staleness guard, conflicting
  values, child natural keys); idempotent re-apply; rollback ⇒ no outbox row; commit ⇒ one event, key = accession, no
  `__TypeId__`; concurrent chunks on overlapping accessions (no deadlock); relay crash / restart; provider contract
  tests for every internal endpoint; search always local (F13).

**Exit:** AC-5 and AC-12 green on gene-service in isolation; public golden files unchanged.

### P5 — Import cutover

**Goal:** import-service parses and orchestrates; gene-service persists.

- [ ] 5.1 Anti-corruption layer: processors build `ParsedProtein`; MapStruct `ParsedProteinMapper` →
  `ProteinEntryUpsert` (absent values stay `null`). Fill `GoTermUpsert.evidenceCode` for file and remote imports, or
  new imports lose the codes that the legacy writer stores (FIX-001 AC-17).
- [ ] 5.2 `CatalogApiItemWriter` using `ProteinIngestionClient`; `ingestionId` = import job id; `sourceType` from the
  file type.
- [ ] 5.3 **One** retry layer only: Spring Batch fault-tolerant step (`retryLimit` from
  `import.catalog-client.retry.max-attempts`, exponential backoff) on 503 / connection errors; Feign
  `Retryer.NEVER_RETRY`; no retry on 4xx.
- [ ] 5.4 Retry exhaustion ⇒ step FAILED with an explicit message (`Catalog service unavailable after N attempts`), job
  FAILED; restart resumes from the last committed chunk (idempotent merge, §3.2).
- [ ] 5.5 Rewrite `ImportUniprotSkipListener` / `ImportProgressChunkListener` on `ParsedProtein`; progress includes
  `created / updated / unchanged / stale`.
- [ ] 5.6 End of job: `POST …/completion`, unless no chunk was sent (4.9); gene-service publishes the new completion
  marker through its outbox. Keep the legacy refresh notification during P6 shadow mode (Q7); remove
  `PostImportCacheEvictionListener` (C10).
- [ ] 5.7 Feign timeouts sized for the largest chunk; compression only when the §3.3 decompression filter is in place
  and measured.
- [ ] 5.8 `docker-compose.yml`: remove `import-service.depends_on.backend` (C9); import-service no longer validates
  catalog tables with JPA.
- [ ] 5.9 Switch `import.writer.mode=catalog-api`.
- [ ] 5.10 Tests: WireMock consumer tests (200, 400, 401, 403, 503, timeout, unknown fields); outage test (3 attempts →
  FAILED) and restart (no duplicate, counts = baseline); light-then-detailed import enriches entries (AC-12); throughput
  vs PERF-001 (≤ +30 %).

**Exit:** AC-3, AC-4 and AC-12 green end-to-end; startup part of AC-10 green for import-service.

### P6 — API-backed analytics refresh, shadow mode & parity

**Goal:** end-of-import Kafka completion triggers a gene-service statistics API call; analytics persists only the
returned aggregate results in its own refresh tables/views, proven equal to the legacy path.

- [ ] 6.1 Inventory every KPI, distribution, filtered and compare output; map each to the statistics API contract and
  existing public JSON shape. Remove catalog entities/repositories from the new path.
- [ ] 6.2 Flyway (`analytics` schema): aggregate result/staging tables, publication metadata and durable pending refresh
  requests/event deduplication. Keep the legacy views alongside the new path for shadow comparison; no `protein_fact`.
- [ ] 6.3 Consumer on `catalog.protein-ingestion.completed.v1`: tolerant local record, durable request registration
  before Kafka acknowledgement, duplicate handling, bounded retries and dead-letter handling for malformed markers.
  Do not subscribe analytics to `catalog.protein-entry.changed.v1`.
- [ ] 6.4 Refresh coordinator per §3.6.1: debounce/maximum scheduling delay, cross-instance single-flight,
  `ProteinStatisticsClient` call with a service token, staging and atomic local publication; analytics cache eviction
  only after commit. Markers arriving during a fetch remain pending for a subsequent run.
- [ ] 6.5 Keep legacy end-of-import publication and refresh running (`analytics.legacy-refresh.enabled=true`, Q7)
  during P5/P6. Completion API retries must not duplicate the new outbox marker; remove legacy producers only in P8.
- [ ] 6.6 Filtered/compare adapters call gene-service's statistics API using the shared search contract. Reuse
  owner-side filter semantics; no local protein specification or direct catalog SQL.
- [ ] 6.7 Read switch `analytics.read-model.source=legacy|catalog-api` for all KPI, compare and filtered endpoints.
- [ ] 6.8 Initial population and recovery: invoke the same API-backed coordinator after the P5 writer switch; persist
  generation/refresh metadata and reconcile aggregate totals. No topic replay or per-accession backfill.
- [ ] 6.9 Parity job on a stable fixture dataset: legacy vs API-backed refresh for every KPI/distribution and all
  ≥ 30 filter fixtures, including compare; totals also match local catalog search `totalElements`.
- [ ] 6.10 Tests: duplicate/out-of-order and burst markers; marker during an active fetch; restart with pending work;
  API timeout/503 and storage rollback keep prior aggregates intact and expose failure; failed requests can recover;
  no partial publication or stale concurrent overwrite; scheduling/configuration and end-to-end freshness measured
  on small and PERF-001 datasets.
- [ ] 6.11 Soak in shadow mode, then set `read-model.source=catalog-api` and `legacy-refresh.enabled=false` only after
  parity sign-off. On failure, stay on/roll back to legacy before P7; do not silently substitute the rejected CQRS
  design.

**Exit:** AC-6 and AC-7 green; parity report signed off; legacy refresh disabled but its code still present.

### P7 — Database isolation (Stage A)

**Goal:** only `gene_service_svc` (through `gene_data_rw`) can touch catalog data.

- [ ] 7.1 Provisioning script (idempotent, versioned under `devops/scripts/db/`): roles of §3.1, per-service passwords
  from secrets, `REVOKE … FROM PUBLIC`, default privileges.
- [ ] 7.2 Per-service datasource credentials in `.env` / Config Server; remove the shared `COMMON_DATASOURCE_*`
  variables (C8).
- [x] 7.3 Fix the analytics local fallback `spring.flyway.default-schema: analytics` (F14).
- [ ] 7.4 Fresh-database provisioning runbook: empty target, service-owned histories, required extensions/roles,
  migration ordering and explicit environment reinitialization. No historical dump or Flyway-history relocation.
- [ ] 7.5 Initialize catalog objects directly in `gene_data` on a fresh database: tables, pooled sequences,
  FTS functions, saved filters, outbox and ingestion state; `gene_data_owner` owns the objects.
  Update baseline, entity mappings and native queries atomically after P6. Exclude all other services' objects.
- [ ] 7.5b Fresh-install test matrix: `gene_data` bootstrap, schema/constraint/index/sequence verification and
  service restart with no pending migrations. No V21 upgrade or V22 move-migration path.
- [ ] 7.6 Gene-service configuration: `hibernate.default_schema: gene_data`, `spring.flyway.default-schema: gene_data`,
  `spring.flyway.user: gene_data_owner`; native queries schema-qualified.
- [ ] 7.7 Revoke the transitional analytics read grants on catalog tables (legacy MVs are no longer refreshed after P6).
- [ ] 7.8 Tests (Testcontainers, plus the replica where available): `analytics_svc` / `import_svc` / `auth_svc` /
  `export_svc` / `audit_service_svc` ⇒ `permission denied for schema gene_data`; producer roles ⇒ permission denied for
  the audit schema; only `gene_service_svc` has catalog DML and only audit-service roles access audit persistence;
  replica read checks; fresh installation and restart retain the expected catalog schema.
- [ ] 7.9 Each service starts on its own without gene-service (AC-10).

**Exit:** AC-2 and AC-10 green on primary and replica.

### P8 — Legacy removal & architecture enforcement

- [ ] 8.1 Delete `common.gene.*`, `common.providers.uniprotkb.*`, `common.uniprot.*`, `common.models.gene`,
  `common.models.filter` and the catalog exceptions from `common-starter`; move import / auth exceptions to their
  owners.
- [ ] 8.2 Delete `DbSchema`, `ViewRefreshRequestedEvent`, `KafkaTopics.ANALYTICS_VIEW_REFRESH_REQUESTED`, the legacy
  producers / consumers, the legacy MVs (analytics migration), `app.legacy-catalog.enabled`,
  `app.security.header-auth.enabled` and `GatewayUserAuthenticationFilter`.
- [ ] 8.3 Remove JPA / data dependencies on catalog code from import-service and analytics-service.
- [ ] 8.4 ArchUnit (shared rule set run in every module): no `@Entity` / Spring Data repository outside the owning
  service; audit entities/repositories exist only in audit-service, and common-starter has no persistence dependency;
  `ProteinEntry` only in gene-service; no stale `com.bioinformatics.dashboard` package or `backend/dashboard` module
  references in build sources; no `com.bioinformatics.common.gene`; no dependency from one service on another
  service's packages; `gene-model-lib` has no component scan, auto-configuration or service implementation beans.
- [ ] 8.5 Maven Enforcer: banned dependencies per module; allow-list for `gene-model-lib`.
- [ ] 8.6 Build check rejecting SQL that references `gene_data.` outside gene-service migrations.
- [ ] 8.7 Negative fixtures prove that each rule fails the build.

**Exit:** AC-1 green; `./mvnw verify` fails on each deliberate violation.

### P9 — Qualification, rollout & handover

- [ ] 9.1 Full `./mvnw verify`; JaCoCo ≥ 80 % on new / changed code (merge policy, ingestion, relay, writer, consumer,
  refresh coordinator, gateway filters); results recorded in this plan or linked reports; anything below 80 % is a
  blocker.
- [ ] 9.2 Contract tests (provider + WireMock consumers) in CI (AC-9).
- [ ] 9.3 Golden-file comparison of the public APIs; Playwright smoke suite (`frontend/e2e`) unchanged (AC-10).
- [ ] 9.4 Performance: import duration ≤ baseline + 30 %; relay p95 ≤ 5 s in steady state; backlog drain time,
  completion delivery delay, statistics API latency/load, refresh scheduling delay and publication freshness recorded
  for the PERF-001 dataset (F12).
- [ ] 9.5 Rollout order: P−1 → P0 → P1 (gene-service identity and producer-side audit event instrumentation) → P2 → P3
  (header auth off after soak) → P4 (relay on) → P5 writer switch → P6 initial API refresh &
  shadow → parity sign-off → P7 → P8. The writer switch precedes API-refresh qualification: while
  `import.writer.mode=legacy-jpa`, imports bypass gene-service's completion/outbox contract. Keep legacy end-of-import
  refresh publication during shadow mode; run an initial API refresh even when no new import occurs. Live filtered/
  compare queries require gene-service; cached aggregates retain their last-success timestamp during outages. Deploy and
  verify
  audit-service consumption, independent schema/migration history and search/retention operations before switching any
  `@Auditable` producer from its legacy sink to Kafka publication.
- [ ] 9.6 Alerts: outbox oldest-unpublished age, relay failures, consumer lag, refresh scheduling delay >
  `max-staleness`,
  aggregate age, statistics API failures/latency, failed/pending refresh requests,
  audit consumer lag/failures and retention-job failures, import retry exhaustion, 401/403 rate on `/internal/**`.
- [ ] 9.7 Runbooks: initial/API-triggered rebuild and failed-refresh recovery, outbox poison row, fresh database
  provisioning and schema-local V1 initialization, role / credential rotation, service-token secret rotation, audit
  retention.
- [ ] 9.8 Final evidence summary in this plan, including evidence per AC and deferred items (Stage B → ARCH-001 Phase
  10; Debezium).

**Exit:** all ACs green; operational sign-off recorded.

---

## 6. Acceptance-criteria traceability

| AC    | Subject                                                              | Phases                   | Evidence                                                                                                                   |
|-------|----------------------------------------------------------------------|--------------------------|----------------------------------------------------------------------------------------------------------------------------|
| AC-1  | Module isolation                                                     | P1, P4, P8               | ArchUnit + Enforcer reports, negative fixtures                                                                             |
| AC-2  | Database ownership (`gene_data`)                                     | P7                       | Permission-denied tests on primary and replica                                                                             |
| AC-3  | Import through the owner's API                                       | P4, P5                   | E2E import, counts = baseline                                                                                              |
| AC-4  | Import write-path resilience                                         | P5                       | Outage + restart test report                                                                                               |
| AC-5  | Reliable catalog events                                              | P1, P4, P9               | Rollback / commit tests, no `__TypeId__`, steady-state p95                                                                 |
| AC-6  | API-backed analytics refresh (configurable freshness)                | P4, P6                   | Completion → statistics API → atomic aggregate save, duplicate/restart/failure tests, refresh timing and KPI parity        |
| AC-7  | Filtered analytics parity                                            | P0, P6                   | ≥ 30 fixture report                                                                                                        |
| AC-8  | Internal API not public                                              | P3                       | 404 / 401 / 403 matrix                                                                                                     |
| AC-9  | Contract safety                                                      | P2, P4, P5               | Tolerant-reader, provider and WireMock consumer tests                                                                      |
| AC-10 | No regression, independent startup                                   | P5, P7, P9               | Golden files, standalone startup, Playwright                                                                               |
| AC-11 | Trust model hardened (new, Q6)                                       | P3                       | Spoofing tests, S2S actor propagation, correlation id in logs and audit                                                    |
| AC-12 | Merge semantics (new, Q3/Q4)                                         | P4, P5                   | Enrichment, no-erase, staleness guard, idempotent re-apply, no delete                                                      |
| AC-13 | gene-service refactor and producer-side common audit instrumentation | P−1, P1                  | Module/runtime identity, AOP event emission and no audit DB dependency in common/producers                                 |
| AC-14 | Audit-service ownership and asynchronous flow                        | P−1, P0, ARCH-001 P8, P9 | Kafka contract/consumer tests, audit-only schema credentials, search authorization, retention and history handoff evidence |

---

## 7. Risk register

| ID  | Risk                                                                                         | Mitigation                                                                                                                                                               |
|-----|----------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| R1  | Last-writer-wins lets a lighter but newer re-import overwrite values present in both sources | Only present fields overwrite; UniProt `entry_version` downgrade guard; counters expose `updated` vs `unchanged`                                                         |
| R2  | Merge requires reading existing aggregates ⇒ import slowdown                                 | Batch fetch by accession set, new-entry fast path, chunk tuning; gate ≤ +30 %                                                                                            |
| R3  | Deadlocks between concurrent ingestions on overlapping accessions                            | Rows locked in accession order; retry on serialization failure                                                                                                           |
| R4  | Outbox growth (≈ 570 k rows per full import)                                                 | Retention cleanup, partial index, backlog alerts                                                                                                                         |
| R5  | Lost refresh work or stale overwrite on duplicate/concurrent completion markers              | Durable pending requests before acknowledgement, cross-instance single-flight, atomic publication and follow-up fetch for markers arriving mid-refresh                   |
| R6  | API aggregation adds catalog load and an availability dependency                             | Reuse owner-side filters, coalesce refreshes, measure API latency/load; keep last complete cached results with freshness metadata and explicit failures for live queries |
| R7  | Rewritten V1 scripts are accidentally used against an existing database                      | Fresh targets only; automatic baselining disabled; checksum validation enabled; no repair/history relocation or supported old-database upgrade                           |
| R8  | Interim HMAC service tokens share the user-token key                                         | Short TTL, `aud` + `typ` checks, scopes; move to auth-service client credentials                                                                                         |
| R9  | Disabling header auth breaks an undiscovered caller                                          | Switch per service, 401 metrics during soak, search for `X-User-*` producers                                                                                             |
| R10 | Kafka type-header removal breaks the legacy consumer                                         | Default-type binding first (P1), round-trip test                                                                                                                         |
| R11 | Revoking grants breaks a hidden reader                                                       | Denial tests in CI; re-grant script kept until P9 exit                                                                                                                   |
| R12 | Stacked retry layers multiply attempts                                                       | Single retry layer (Spring Batch); Feign retryer disabled                                                                                                                |
| R13 | Audit concerns leak into common-starter or producer services                                 | Common contains producer instrumentation only; no persistence dependencies/credentials; audit-service exclusively owns entity, repository, schema, APIs and retention    |
| R14 | Module rename breaks discovery, routing, deployment selectors or config loading              | P−1 inventory; update service ID and deployment references atomically; startup/route/manifest checks and rollback map                                                    |
| R15 | Obsolete cross-service objects return through the old catalog migration chain                | Remove the old chain; verify fresh V1 creates only catalog/saved-filter objects; each service owns its schema-local V1 history                                           |

---

## 8. Definition of done

- [ ] P−1–P9 status, dated verification evidence, coverage and deviations are recorded in this plan or linked reports.
- [ ] `analyse.md`, `overview.md`, `domain-model.md` and `event-catalog.md` match the implementation.
- [ ] AC-1 … AC-14 have automated, repeatable evidence.
- [ ] `api-contract.md` unchanged; frontend unchanged; Playwright smoke green.
- [ ] Gene-service is the only catalog persistence owner; `gene_data` is private to `gene_data_rw`.
- [ ] `com.bioinformatics.common.audit` contains producer-side AOP/event publishing only; audit-service alone owns audit
  schema, persistence, search APIs, retention and migrations.
- [ ] No service authenticates users from `X-User-*` headers.
- [ ] JaCoCo ≥ 80 % on new / changed backend code.
- [ ] Stage B remains deferred to ARCH-001 Phase 10.

