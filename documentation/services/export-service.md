# Export service

[Developer home](../README.md) | [HTTP API](../api-contract.md#6-export-endpoints) | [Known gaps](../known-gaps.md)

**Does:** exports selected protein fields to CSV, TSV, JSON, or Excel as background pipelines.

**Owns:** pipeline and execution records in `export_data`, and the generated files under `/app/bio-export`.

## How a pipeline runs

1. `POST /pipelines` saves the filter, fields, format, and provider (`X-Data-Provider`), starts a batch job, and answers `201`.
2. The job asks gene-service for the row count. Zero rows fails the job. More than 100,000 rows only logs a warning.
3. Rows are read from the local catalog or the UniProt API and written as segments. Catalog rows are in ID order; the sort field of the filter is not used.
4. The segments are assembled into one file, and the pipeline becomes `COMPLETED`.

Statuses: `QUEUED`, `RUNNING`, `COMPLETED`, `FAILED`, `CANCELLED`.

**Good to know**

- Only the owner can see or change a pipeline. Others, including admins, get `403`. A deleted pipeline returns `410`.
- Retry works only on a finished pipeline (`409` otherwise). It creates a **new** pipeline with a new ID.
- Delete stops a running job and hides the pipeline at once. Its files and records are removed after 30 days (`APP_EXPORT_CLEANUP_RETENTION_DAYS`). The check runs at startup and then once a day (`APP_EXPORT_CLEANUP_INTERVAL`). A pipeline that cannot be removed is tried again at the next check.
- `/download` returns metadata as JSON; `/download-file` streams the file.

## Code map

| Package | Contents |
|---|---|
| `controller`, `service` | Endpoints, ownership checks, lifecycle, storage, cleanup |
| `batch` | Job flow, row count step, readers |
| `processor`, `writer`, `assembler` | Field selection, one writer per format, file assembly |
| `client` | Row count call to gene-service |

## Where to change and test

| Change | Entry point | Test |
|---|---|---|
| Endpoint or download | [ExportPipelineController](../../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/controller/ExportPipelineController.java) | [ExportPipelineControllerIntegrationTest](../../backend/services/export-service/src/test/java/com/bioinformatics/exportservice/controller/ExportPipelineControllerIntegrationTest.java) |
| Lifecycle | [ExportPipelineService](../../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/service/ExportPipelineService.java) | [ExportPipelineServiceTest](../../backend/services/export-service/src/test/java/com/bioinformatics/exportservice/service/ExportPipelineServiceTest.java), [ExportPipelineLifeCycleServiceTest](../../backend/services/export-service/src/test/java/com/bioinformatics/exportservice/service/ExportPipelineLifeCycleServiceTest.java) |
| Job steps | [Batch package](../../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/batch/) | [ExportJobIntegrationTest](../../backend/services/export-service/src/test/java/com/bioinformatics/exportservice/batch/ExportJobIntegrationTest.java) runs the whole job, [ValidateAndEstimateTaskletTest](../../backend/services/export-service/src/test/java/com/bioinformatics/exportservice/batch/ValidateAndEstimateTaskletTest.java) |
| Cleanup | [ExportCleanupJob](../../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/service/ExportCleanupJob.java) | [ExportCleanupJobTest](../../backend/services/export-service/src/test/java/com/bioinformatics/exportservice/service/ExportCleanupJobTest.java) |
| File format | [Writers](../../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/writer/), [assemblers](../../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/assembler/) | [ExportWritersTest](../../backend/services/export-service/src/test/java/com/bioinformatics/exportservice/writer/ExportWritersTest.java), [SegmentAssemblersTest](../../backend/services/export-service/src/test/java/com/bioinformatics/exportservice/assembler/SegmentAssemblersTest.java) |
