# Audit service

[Developer home](../README.md) | [HTTP API](../api-contract.md#7-audit-endpoints) | [Events](../event-catalog.md#audit-events) | [Known gaps](../known-gaps.md)

**Does:** stores audit events from the other services and serves the admin search `POST /api/v1/admin/audit`.

**Owns:** `audit_log.audit_event`. Other services publish events; they never write this table.

## How it works

1. A controller method annotated with `@Auditable` triggers the shared [AuditEventPublisher](../../backend/libs/common-starter/src/main/java/com/bioinformatics/common/audit/service/AuditEventPublisher.java), which sends to `audit.events.log` in the background.
2. [AuditConsumer](../../backend/services/audit-service/src/main/java/com/bioinformatics/auditservice/service/AuditConsumer.java) skips event IDs already marked in Redis (24 hours), saves the event, then acknowledges it.
3. A unique constraint on `event_id` blocks duplicates even if the Redis marker is gone.

Publishing is **best effort**. If the queue is full or Kafka is down, the failure is logged and the business request still succeeds. To trace a missing event, search the producer's logs for `Audit publish` or `Audit send` first, then the audit-service logs.

## Where to change and test

| Change | Entry point | Test |
|---|---|---|
| Audit a new endpoint | `@Auditable` on the controller method | That service's `*ControllerAuditTest` |
| Search filters | [AuditSearchRequest](../../backend/services/audit-service/src/main/java/com/bioinformatics/auditservice/dto/AuditSearchRequest.java), [AuditLogController](../../backend/services/audit-service/src/main/java/com/bioinformatics/auditservice/controller/AuditLogController.java) | [AuditLogControllerIntegrationTest](../../backend/services/audit-service/src/test/java/com/bioinformatics/auditservice/controller/AuditLogControllerIntegrationTest.java) |
| Payload or deduplication | [AuditLogEvent](../../backend/libs/shared-models/src/main/java/com/bioinformatics/shared/models/kafka/events/AuditLogEvent.java), [AuditConsumer](../../backend/services/audit-service/src/main/java/com/bioinformatics/auditservice/service/AuditConsumer.java) | [AuditPublisherConsumerTest](../../backend/services/audit-service/src/test/java/com/bioinformatics/auditservice/service/AuditPublisherConsumerTest.java), [AuditConsumerTest](../../backend/services/audit-service/src/test/java/com/bioinformatics/auditservice/service/AuditConsumerTest.java) |
| Schema | New file in the [migrations folder](../../backend/services/audit-service/src/main/resources/migration/) | [AuditLogRepositoryIntegrationTest](../../backend/services/audit-service/src/test/java/com/bioinformatics/auditservice/repository/AuditLogRepositoryIntegrationTest.java) |
