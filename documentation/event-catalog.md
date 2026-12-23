# Event catalog

[Developer home](README.md) | [System architecture](architecture/system.md)

## Current events

| Topic | Producer | Consumer (group) | Key | Payload |
|---|---|---|---|---|
| `protein.events.imported` (3 partitions) | [Import](services/import-service.md), after a completed job | [Analytics](services/analytics-service.md) (`analytics-view-refreshers`) | Job ID | [ViewRefreshRequestedEvent](../backend/libs/shared-models/src/main/java/com/bioinformatics/shared/models/kafka/events/ViewRefreshRequestedEvent.java) |
| `audit.events.log` (6 partitions) | All services with `@Auditable` endpoints | [Audit](services/audit-service.md) (`audit-logger`) | Event ID | [AuditLogEvent](../backend/libs/shared-models/src/main/java/com/bioinformatics/shared/models/kafka/events/AuditLogEvent.java) |

Topics are created by [Compose](../docker-compose.yml) and the [Kubernetes topic job](../devops/kubernetes/kafka-init-topics/configmap.yaml). Those scripts also create five topics that no backend code uses yet: `export.events.completed`, `auth.events.authenticated`, `nlq.events.executed`, `structure.events.viewed`, and `notification.events.trigger`.

## Conventions

- **Format:** JSON without Java type headers. Each consumer declares the type it expects, so changing a payload means updating producer and consumer together.
- **Acknowledgement:** consumers acknowledge manually, after their work.
- **Duplicates:** consumers must accept the same event twice. Both use a Redis marker kept for 24 hours.
- **Ordering:** guaranteed only within one partition, so only for the same key.
- **IDs:** the event ID or job ID identifies the work. The correlation ID only traces a request across services.
- **Content:** never put secrets or raw request bodies in a payload.

## Import refresh

A refresh event starts the view refresh, but an acknowledged event does not prove that every view was refreshed. See [stale numbers](services/analytics-service.md#why-are-the-numbers-stale).

## Audit events

Publishing is asynchronous and best effort, so events can be lost if Kafka is down. See [how audit works](services/audit-service.md#how-it-works).

## Catalog events

**Planned, not active** ([ARCH-002](implementation/ARCH-002/overview.md)):

| Topic | Purpose |
|---|---|
| `catalog.protein-entry.changed.v1` | One event per changed protein, keyed by accession |
| `catalog.protein-ingestion.completed.v1` | End of an ingestion; will replace `protein.events.imported` |

The [contracts](../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/event/) and the outbox table ([V2 migration](../backend/services/gene-service/src/main/resources/migration/V2__catalog_traceability.sql)) exist, but nothing publishes to or consumes from these topics.
