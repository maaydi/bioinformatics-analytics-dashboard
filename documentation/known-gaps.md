# Known gaps

[Developer home](README.md) | [Ticket workflow](constitution.md#ticket-workflow)

Defects and unfinished work found in the current code, ready to be planned. This is the only list: service pages link here.

- **Priority** is a proposal: **P1** wrong data or security, **P2** users see wrong behavior, **P3** cleanup.
- **Evidence:** *run* means reproduced by running the compiled classes, *test* means an existing test asserts it, *code* means found by reading the code. Reproduce *code* items before fixing them.

## Backlog

| ID | Area | Gap | Priority | Evidence | Ticket |
|---|---|---|---|---|---|
| [GAP-05](#gap-05) | Import | TSV files are accepted but never imported | P2 | run | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-17](#gap-17) | Import | Uploaded files are never deleted | P2 | code | Not planned |
| [GAP-18](#gap-18) | Import | A completed import can show less than 100% | P3 | code | Not planned |
| [GAP-06](#gap-06) | Analytics, gene | Cached results stay stale for up to 6 hours after an import | P2 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-07](#gap-07) | Gene, frontend | CSV export endpoint is a stub | P3 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-08](#gap-08) | Several | Client mistakes return `500` instead of `4xx` | P2 | mixed | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-09](#gap-09) | Analytics | A failed view refresh is never retried | P2 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-10](#gap-10) | Export | One setting controls both cleanup age and frequency | P3 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-11](#gap-11) | Tooling | Helper scripts and config guide are outdated | P3 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-12](#gap-12) | All | Code comments cite documentation sections that moved | P3 | code | [FIX-001](implementation/FIX-001/overview.md) |

**Planning notes**

- GAP-05 to GAP-12 are planned in [FIX-001](implementation/FIX-001/plan.md), with the order of work and the [open decisions](implementation/FIX-001/analyse.md).
- Data imported before the phase 1 fixes of [FIX-001](implementation/FIX-001/plan.md) (2026-12-23) can have wrong accessions, keywords, and GO terms, and must be imported again. No cleanup of old rows is planned.
- [ARCH-002](implementation/ARCH-002/plan.md) will rework import writes (P5) and analytics refresh (P6), which overlaps with GAP-06 and GAP-09.

**Workflow.** When you plan a gap, create its [ticket folder](constitution.md#ticket-workflow) and put the ticket ID in the table. When it is fixed, remove the entry here and update the affected pages. Do not reuse IDs.

## Details

<a name="gap-05"></a>

### GAP-05: TSV files are accepted but never imported

- **Problem:** TSV rows go through the parser for `.dat` tags, so rows are rejected as malformed and skipped.
- **Impact:** the upload is accepted, but its proteins are not imported. Above the skip limit (1,000), the job fails.
- **Start at:** [UniProtImportJobConfig](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/fileloader/UniProtImportJobConfig.java)
- **Done when:** either TSV has its own row mapper with a documented column layout, or `.tsv` is removed from the accepted extensions and the UI.

<a name="gap-06"></a>

### GAP-06: Stale caches after an import

- **Problem:** analytics and gene results are cached in Redis for 6 hours. The import job clears only the caches registered in its own service, and does so before the views are refreshed.
- **Impact:** dashboards, search, and protein detail can show old data after a successful import.
- **Start at:** [PostImportCacheEvictionListener](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/listener/PostImportCacheEvictionListener.java), [ViewRefreshConsumer](../backend/services/analytics-service/src/main/java/com/bioinformatics/analyticsservice/materializeviews/service/ViewRefreshConsumer.java)
- **Done when:** analytics clears its caches after the views are refreshed, gene clears its local-catalog caches after an import, and a test covers both.

<a name="gap-07"></a>

### GAP-07: CSV export endpoint is a stub

- **Problem:** `POST /api/genes/export-csv` always fails with `500`, and the Angular [genes service](../frontend/src/app/features/genes/genes.service.ts) still has an unused method for it.
- **Impact:** dead code. No UI component calls it, and export pipelines already cover CSV. API clients that call it get an error.
- **Start at:** [GeneController](../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/controller/GeneController.java)
- **Done when:** the endpoint and its Angular method are removed, or the endpoint is implemented.

<a name="gap-08"></a>

### GAP-08: Client mistakes return 500

| Request | Expected | Evidence |
|---|---|---|
| Upload with an unsupported extension | `422` | run |
| Upload without `file` | `400` | test, which asserts the current `5xx` |
| Remote import with an unknown filter | `404` | code |
| Unknown `X-Data-Provider` value | `400` | code |
| Audit search without `page` or `size` | `400`, or default values | code |
| Download of an export that is not completed | `409` | code |

- **Impact:** the UI cannot show a useful message, and client mistakes look like server failures in monitoring.
- **Start at:** [GlobalExceptionHandler](../backend/libs/common-starter/src/main/java/com/bioinformatics/common/exception/GlobalExceptionHandler.java), [FileTypeValidator](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/validator/FileTypeValidator.java)
- **Done when:** each row returns the expected status and has a controller test.

<a name="gap-09"></a>

### GAP-09: Failed view refreshes are not retried

- **Problem:** after 3 failed attempts, the error is logged, the job is marked as processed, and the event is acknowledged. The refresh method is also marked `@Async`, but async is not enabled in analytics, so it blocks the Kafka listener thread.
- **Impact:** one view can stay outdated until the next import.
- **Start at:** [MaterializedViewRefreshService](../backend/services/analytics-service/src/main/java/com/bioinformatics/analyticsservice/materializeviews/service/MaterializedViewRefreshService.java)
- **Done when:** a failed refresh is retried or can be triggered again, and the unused `@Async` is removed. Do not simply enable async: the event would then be acknowledged before the refresh ends.

<a name="gap-10"></a>

### GAP-10: Export cleanup uses one setting for two purposes

- **Problem:** `app.export.cleanup.retention-days` (30) sets how far back the cleanup looks and also how often it runs.
- **Impact:** files of deleted exports can stay on disk for up to about 30 days, and changing one behavior changes the other.
- **Start at:** [ExportCleanupJob](../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/service/ExportCleanupJob.java)
- **Done when:** the schedule has its own setting, and cleanup also catches deletions missed while the service was down.

<a name="gap-11"></a>

### GAP-11: Outdated scripts and config guide

- **Scripts** in [`devops/scripts/`](../devops/scripts/): `run-all-docker.sh` leaves out audit-service and starts analytics before gene, `build-module.sh` does not know audit-service, `start-dev.sh` starts only gene-service, and `db-migrate.sh` points to a folder that does not exist.
- **Guide:** [backend-config/README.md](../backend-config/README.md) lists some old variable names.
- **Done when:** each script is fixed or deleted, and the guide matches `.env.example`.

<a name="gap-12"></a>

### GAP-12: Code comments cite moved documentation sections

- **Problem:** comments cite old sections of `overview.md`, `domain-model.md`, and `validation-rules.md`. The [overview page](overview.md) maps its old numbers; the other two pages do not.
- **Start at:** search the code for `overview.md`, `domain-model.md`, and `validation-rules.md`.
- **Done when:** comments link to the current page without a section number. Leave applied SQL migrations alone, because editing them changes their Flyway checksum.

<a name="gap-17"></a>

### GAP-17: Uploaded files are never deleted

- **Problem:** each upload is stored under its own generated name, and nothing removes it after the job. Before FIX-001 task 2.2, a new upload with the same name replaced the old one, so the folder grew more slowly.
- **Impact:** the upload volume fills up. A file can be 2 GB, and the Kubernetes volume is 10 GB. Uploads then fail.
- **Start at:** `saveImportFile` in [ImportService](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/service/ImportService.java), [ImportJobDatabaseListener](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/listener/ImportJobDatabaseListener.java)
- **Also check:** [JobRecoveryRunner](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/service/JobRecoveryRunner.java) restarts an unfinished job at startup and needs its file, so only the files of completed jobs are safe to delete right away.
- **Done when:** the file of a completed job is deleted, and files of failed jobs are deleted after a set time.

<a name="gap-18"></a>

### GAP-18: Completed imports can show less than 100%

- **Problem:** progress is the number of stored proteins divided by the number of entries in the file. Skipped entries are not counted.
- **Impact:** an import where every protein already exists ends as `COMPLETED` with 0%.
- **Start at:** `calculateProgress` in [ImportJobMapper](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/mapper/ImportJobMapper.java)
- **Done when:** a completed job shows 100%, and skipped entries count as processed while a job runs.
