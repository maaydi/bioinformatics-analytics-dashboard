# Domain model and schema ownership

[Developer home](README.md) | [System architecture](architecture/system.md) | [Validation](validation-rules.md)

<a name="current-fresh-install-baseline-decision-2026-11-16"></a>

## Current persistence

One PostgreSQL database, one schema and one Flyway history per service. The SQL files are the source for columns, constraints, and indexes.

| Owner | Schema | Contents | Migrations |
|---|---|---|---|
| Gene | `public` | Catalog, saved filters, and (V2) ingestion records and outbox | [Gene SQL](../backend/services/gene-service/src/main/resources/migration/) |
| Import | `import_batch` | Import jobs | [Import SQL](../backend/services/import-service/src/main/resources/db/migration/) |
| Analytics | `analytics` | Materialized views, refresh log | [Analytics SQL](../backend/services/analytics-service/src/main/resources/db/migration/) |
| Export | `export_data` | Pipelines, job executions | [Export SQL](../backend/services/export-service/src/main/resources/db/migration/) |
| Auth | `auth` | Users, refresh tokens | [Auth SQL](../backend/services/auth-service/src/main/resources/db/migration/) |
| Audit | `audit_log` | Audit events | [Audit SQL](../backend/services/audit-service/src/main/resources/migration/) |

**To change a schema:** add a new migration in the owning service and never edit one that has been applied. For the catalog, check import, export, and analytics too. [FreshDatabaseMigrationTest](../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/migration/FreshDatabaseMigrationTest.java) runs the service migrations on an empty database.

## Entity relationship overview

```mermaid
erDiagram
    protein_entry }o--o{ keyword : protein_keyword
    protein_entry }o--o{ go_term : protein_go_term
    protein_entry ||--o{ protein_feature : has
    protein_entry ||--o{ cross_reference : has
    protein_entry ||--o{ protein_comment : has
    protein_entry ||--o{ protein_publication : has
    protein_entry ||--o{ host_organism : has
```

| Table | Notes |
|---|---|
| `protein_entry` | One row per `accession`, which is unique. Holds the searchable fields and the full-text search vector |
| `keyword`, `go_term` | Shared lookup tables |
| `protein_feature`, `cross_reference`, `protein_comment`, `protein_publication`, `host_organism` | Details of one protein |
| `saved_filter` | Search criteria per user; `(username, name)` is unique. Not linked to the catalog |

- How search criteria become queries: [local specification](../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/specification/GeneSpecification.java).
- How `.dat` tags become columns: [tag handlers](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/fileloader/processor/handler/).

## Target persistence ownership (ARCH-002)

The catalog will move from `public` to `gene_data`, and only gene-service will access it. Until then, import writes to `public`, and analytics and export read from it. See [current versus planned](architecture/system.md#current-versus-planned).
