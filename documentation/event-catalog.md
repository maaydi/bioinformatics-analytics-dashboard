# Event catalog

[Developer home](README.md) | [System architecture](architecture/system.md)

## Current events

| Topic | Producer | Consumer (group) | Key | Payload |
|---|---|---|---|---|
| `protein.events.imported` (3 partitions) | [Import](services/import-service.md), after a completed job | [Analytics](services/analytics-service.md) (`analytics-view-refreshers`), [gene](services/gene-service.md) (`gene-cache-evictors`) | Job ID | [ViewRefreshRequestedEvent](../backend/libs/shared-models/src/main/java/com/bioinformatics/shared/models/kafka/events/ViewRefreshRequestedEvent.java) |
| `audit.events.log` (6 partitions) | All services with `@Auditable` endpoints | [Audit](services/audit-service.md) (`audit-logger`) | Event ID | [AuditLogEvent](../backend/libs/shared-models/src/main/java/com/bioinformatics/shared/models/kafka/events/AuditLogEvent.java) |

Topics are created by [Compose](../docker-compose.yml) and the [Kubernetes topic job](../devops/kubernetes/kafka-init-topics/configmap.yaml). Those scripts also create five topics that no backend code uses yet: `export.events.completed`, `auth.events.authenticated`, `nlq.events.executed`, `structure.events.viewed`, and `notification.events.trigger`.

## Conventions

- **Format:** JSON without Java type headers. Each consumer declares the type it expects, so changing a payload means updating producer and consumer together.
- **Acknowledgement:** consumers acknowledge manually, after their work.
- **Duplicates:** consumers must accept the same event twice. Analytics and audit use a Redis marker kept for 24 hours. Gene only clears caches, so it needs none.
- **Failures:** analytics and gene retry an event every 60 seconds until it succeeds. Audit skips it after 10 immediate attempts.
- **Ordering:** guaranteed only within one partition, so only for the same key.
- **IDs:** the event ID or job ID identifies the work. The correlation ID only traces a request across services.
- **Content:** never put secrets or raw request bodies in a payload.

## Import refresh

The event refreshes the analytics views, then clears the analytics caches. It is acknowledged only when every view was refreshed. Gene-service receives the same event and clears its own caches. See [stale numbers](services/analytics-service.md#why-are-the-numbers-stale).

## Audit events

Publishing is asynchronous and best effort, so events can be lost if Kafka is down. See [how audit works](services/audit-service.md#how-it-works).

## Catalog events

**In progress** ([ARCH-002](implementation/ARCH-002/overview.md)). Nothing consumes these topics yet.

| Topic | Purpose | Partitions | Kept | State |
|---|---|---|---|---|
| `catalog.protein-entry.changed.v1` | One event per changed protein, keyed by accession | 6 | Last event per protein (`compact`) | Published for proteins written through the internal ingestion API, which no service calls yet |
| `catalog.protein-ingestion.completed.v1` | End of an ingestion with its counters, keyed by ingestion ID; will replace `protein.events.imported` | 3 | 7 days | Published once per ingestion, by the completion call of the same API |

The setup scripts do not change a topic that already exists. If Kafka created one of these topics by itself, it has one partition and no compaction: delete it and run the script again.

The payloads are defined in the [contracts](../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/event/). Gene-service saves each event in its outbox table, in the same transaction as the change. The [relay](services/gene-service.md#outbox-relay) then sends it to Kafka.

- **Duplicates:** an event can arrive twice, with the same `eventId`.
- **Order:** the events of one protein arrive in the order of their revision. If the relay gives up on an event, it is missing, and the next one contains the full state.
