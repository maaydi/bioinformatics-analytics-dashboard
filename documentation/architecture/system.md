# System architecture

[Developer home](../README.md) | [Security](security.md) | [Platform](platform.md)

An Angular app calls one API gateway, which routes to six Spring Boot services. Protein search reads either local PostgreSQL or the live UniProt API. Import is a separate batch job that fills the local catalog, and dashboards are computed from that catalog.

```mermaid
flowchart LR
    Browser["Angular app"] --> Gateway["API gateway"]
    Gateway --> Auth["Auth"]
    Gateway --> Gene["Gene"]
    Gateway --> Import["Import"]
    Gateway --> Export["Export"]
    Gateway --> Analytics["Analytics"]
    Gateway --> Audit["Audit"]
    Gene --> UniProt["UniProt API"]
    Import --> UniProt
    Export --> UniProt
    Import -->|saved filter| Gene
    Export -->|row count| Gene
    Gene --> Catalog[("public: catalog")]
    Import -->|writes| Catalog
    Export -->|reads| Catalog
    Analytics -->|reads| Catalog
    Analytics --> Views[("analytics: views")]
    Import -->|protein.events.imported| Kafka["Kafka"]
    Kafka --> Analytics
    Kafka -->|audit.events.log| Audit
```

The business services also publish to `audit.events.log`. Those arrows are left out to keep the diagram readable.

**Stack:** Java 25, Spring Boot 4, Spring Cloud (Gateway, Config, Eureka), Spring Batch, PostgreSQL 16 with a read replica, Kafka, Redis, Flyway. Angular 21 with signals, NgRx Signals, Material, AG Grid, and ECharts.

## Ownership

All services share one PostgreSQL database. Each has its own schema and Flyway history.

| Service | Does | Owns schema | Also touches |
|---|---|---|---|
| [Gene](../services/gene-service.md) | Search, detail, autocomplete, saved filters | `public` | UniProt API |
| [Import](../services/import-service.md) | File and remote batch imports | `import_batch` | **Writes** `public` directly; UniProt API |
| [Analytics](../services/analytics-service.md) | Dashboard and filtered aggregates | `analytics` | **Reads** `public` |
| [Export](../services/export-service.md) | Background exports and downloads | `export_data`, export files | **Reads** `public`; UniProt API |
| [Auth](../services/auth-service.md) | Login, tokens, passwords | `auth` | |
| [Audit](../services/audit-service.md) | Stores and searches audit events | `audit_log` | |
| [Frontend](../services/frontend.md) | UI, session, view state | | Gateway only |

A change to the `public` catalog schema therefore affects gene, import, export, and analytics.

## Main flows

**Search proteins.** Angular sends `POST /api/genes/search` with an `X-Data-Provider` header (`postgres` or `uniprotKb`). The gateway validates the JWT and forwards the request. Gene-service validates the JWT again, then dispatches to the matching provider.

**Import, then refresh the dashboard.**

1. An admin uploads a file or picks a saved filter. Import answers `202` and runs a Spring Batch job.
2. The job writes proteins to `public`, then publishes `ViewRefreshRequestedEvent` to `protein.events.imported`.
3. Analytics consumes the event and refreshes six materialized views. A failed refresh is retried.
4. Analytics and gene-service clear their cached results, so the new data shows up. If it does not, see [stale numbers](../services/analytics-service.md#why-are-the-numbers-stale).

**Export.** The user creates a pipeline (`201`). A batch job asks gene-service for the row count, reads rows from PostgreSQL or UniProt, and builds the file. The UI polls the status, then downloads.

## Current versus planned

[ARCH-002](../implementation/ARCH-002/overview.md) is in progress. Its goal is that only gene-service touches the catalog.

| Topic | Today | Target |
|---|---|---|
| Catalog schema | `public`, shared | `gene_data`, gene-service only |
| Import writes | JPA, directly to the catalog | Gene-service ingestion API |
| Analytics refresh | `protein.events.imported`, then SQL views | `catalog.protein-ingestion.completed.v1`, then the gene statistics API |
| Catalog events | Outbox and relay to Kafka are active, but only for the ingestion API, which no service calls yet | Every catalog change |

These classes belong to the target and are not on a runtime path yet: `ProteinMergeService`, `ProteinIngestionClient`, `ProteinStatisticsClient`.
