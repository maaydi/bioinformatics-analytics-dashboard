# PIPE-001 Implementation Plan

## Tasks

1. Analyze requirements and update plan
2. Resolve ambiguities (file storage, Excel library, segment assembly, provider compatibility)
3. Create DB migration for `export_pipeline` and `export_job_execution` tables
4. Implement entity layer (`ExportPipeline`, `ExportJobExecution`)
5. Implement repository layer
6. Implement DTOs and MapStruct mappers
7. Implement `ExportFileStorageService`
8. Implement format writers (CSV, TSV, JSON, Excel)
9. Implement Spring Batch job config (`ExportJobConfig`)
10. Implement batch components (`ExportItemReader`, `ExportItemProcessor`, `ExportItemWriter`, `ExportJobListener`)
11. Implement `ExportPipelineService`
12. Implement `ExportPipelineController`
13. Add audit hooks for pipeline events
14. Implement scheduled cleanup job for old exports
15. Implement Angular models
16. Implement `ExportPipelineService` (frontend)
17. Implement `ExportPipelineWizardComponent`
18. Implement `FieldPickerComponent`
19. Implement `ExportPipelineListComponent`
20. Write backend unit tests
21. Write frontend unit tests
22. Write integration tests
23. Update documentation and implementation plan

## Status

- [x] Requirements analyzed
- [x] Ambiguities resolved (see analyse.md)
- [x] DB migration created
- [x] Entities implemented
- [x] Repositories implemented
- [x] DTOs and mappers implemented
- [x] ExportFileStorageService implemented
- [x] Format writers implemented
- [x] Spring Batch job config implemented
- [x] Batch components implemented
- [x] ExportPipelineService implemented
- [x] ExportPipelineController implemented
- [ ] Audit hooks wired
- [x] Scheduled cleanup job implemented
- [ ] Angular models defined
- [ ] Frontend service implemented
- [ ] ExportPipelineWizardComponent implemented
- [ ] FieldPickerComponent implemented
- [x] ExportPipelineListComponent implemented
- [x] Backend unit tests written
- [ ] Frontend unit tests written
- [x] Integration tests written
- [ ] Documentation updated
- [ ] Code reviewed
- [ ] Coverage ≥ 80 %

---

## Detailed Checklist

### Database Migration (`V1__export_pipeline.sql`)

- [x] `export_pipeline` table created with all required columns and indexes
- [x] `export_job_execution` table created for chunk progress tracking
- [x] Migration file: `backend/services/export-service/src/main/resources/db/migration/V1__export_pipeline.sql`

### Backend — Entity Layer

- [x] `ExportPipeline` entity:
    - [x] `id: Long` (auto-generated), `userId: String` (username), `name: String`, `description: String`
    - [x] `filterJson: JsonNode` (`@JdbcTypeCode(SqlTypes.JSON)`) — serialized GeneSearchRequest
    - [x] `format: ExportFormat` (enum: CSV, TSV, JSON, EXCEL)
    - [x] `fieldSchema: JsonNode` (`@JdbcTypeCode(SqlTypes.JSON)`) — ordered field names as JSONB array
    - [x] `status: ExportStatus` (enum: QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED)
    - [x] `estimatedRows: Long`, `actualRows: Long`
    - [x] `filePath: String`, `fileSizeBytes: Long`
    - [x] `errorMessage: String`, `jobExecutionId: Long`
    - [x] `createdAt`, `startedAt`, `completedAt`, `deletedAt`, `durationMs` (Instant)
    - [x] Helper methods: `isTerminal()`, `isDeleted()`
    - [x] `@PrePersist` lifecycle hook for `createdAt`
- [x] `ExportJobExecution` entity (tracks chunk progress):
    - [x] `id: Long` (auto-generated)
    - [x] `pipeline: ExportPipeline` (ManyToOne, LAZY fetch, cascade delete)
    - [x] `jobExecutionId: Long` (unique, reference to Spring Batch job execution)
    - [x] `chunksTotal: Integer`, `chunksProcessed: Integer`
    - [x] `updatedAt: Instant`
    - [x] Helper method: `getProgressPercent()`
    - [x] `@PrePersist` and `@PreUpdate` lifecycle hooks

### Backend — Repository Layer

- [x] `ExportPipelineRepository extends JpaRepository<ExportPipeline, Long>`:
    - [x] `findByUserIdAndDeletedAtIsNullOrderByCreatedAtDesc(String userId, Pageable pageable): Page<ExportPipeline>`
    - [x] 
      `findByUserIdAndStatusAndDeletedAtIsNull(String userId, ExportStatus status, Pageable pageable): Page<ExportPipeline>`
    - [x] `findByIdAndUserIdAndDeletedAtIsNull(Long id, String userId): Optional<ExportPipeline>`
    - [x] `countByUserIdAndStatusAndDeletedAtIsNull(String userId, ExportStatus status): long`
    - [x] Repository file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/repository/ExportPipelineRepository.java`
- [x] `ExportJobExecutionRepository extends JpaRepository<ExportJobExecution, Long>`:
    - [x] `findByPipelineId(Long pipelineId): Optional<ExportJobExecution>`
    - [x] Repository file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/repository/ExportJobExecutionRepository.java`

### Backend — DTOs

- [x] `ExportPipelineCreateRequest`:
    - [x] `@NotBlank @Size(max=200) String name`
    - [x] `@Size(max=500) String description`
    - [x] `@NotNull JsonNode filter` — filter criteria (flexible JSON structure)
    - [x] `@NotNull ExportFormat format`
    - [x] `@NotEmpty @Size(max=50) List<@NotBlank String> fieldSchema`
    - [x] DTO file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/dto/ExportPipelineCreateRequest.java`
- [x] `ExportPipelineResponse`:
    - [x] `Long id`, `String name`, `String description`, `ExportFormat format`, `List<String> fieldSchema`
    - [x] `ExportStatus status`, `Long estimatedRows`, `Long actualRows`
    - [x] `String filePath`, `Long fileSizeBytes`, `String errorMessage`
    - [x] `Instant createdAt`, `Instant startedAt`, `Instant completedAt`, `Long durationMs`
    - [x] DTO file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/dto/ExportPipelineResponse.java`
- [x] `ExportJobStatusResponse`:
    - [x] `Long pipelineId`, `ExportStatus status`, `Integer progressPercent`
    - [x] `Integer chunksProcessed`, `Integer chunksTotal`, `String currentStep`
    - [x] `Instant updatedAt`
    - [x] DTO file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/dto/ExportJobStatusResponse.java`
- [x] `ExportFieldSchema`:
    - [x] `String fieldName`, `String displayName`, `String dataType` (STRING, NUMBER, BOOLEAN, DATE, ARRAY)
    - [x] `String description`, `boolean available`
    - [x] DTO file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/dto/ExportFieldSchemaDto.java`
- [x] `DownloadUrlDto`:
    - [x] `String downloadUrl`, `String filename`, `Long fileSizeBytes`, `String contentType`
    - [x] DTO file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/dto/DownloadUrlDto.java`
- [x] `ExportPipelineRetryRequest`:
    - [x] `@NotNull Long pipelineId` (re-run existing pipeline with same config)
    - [x] DTO file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/dto/ExportPipelineRetryRequest.java`

### Backend — Mappers

- [x] `ExportPipelineMapper` (MapStruct):
    - [x] `toDto(ExportPipeline): ExportPipelineResponse` — converts JSONB fieldSchema to List<String>
    - [x] `toEntity(ExportPipelineCreateRequest, String userId): ExportPipeline` — creates entity from request
    - [x] Mapper file:
      `backend/services/export-service/src/main/java/com/bioinformatics/exportservice/mapper/ExportPipelineMapper.java`

### Backend — File Storage Service

- [x] `ExportFileStorageService` (`service/export/`):
    - [x] `createPipelineDirectory(Long userId, Long pipelineId): Path`
        - [x] Use APP_EXPORT_TEMP_DIR=/app/bio-export
        - [x] Creates `${APP_EXPORT_TEMP_DIR}/{userId}/{pipelineId}/`
        - [x] Creates `segments/` subdirectory
    - [x] `getSegmentPath(Long userId, Long pipelineId, int chunkNumber, ExportFormat format): Path`
    - [x] `getFinalFilePath(Long userId, Long pipelineId, ExportFormat format): Path`
    - [x] `assembleSegments(Long userId, Long pipelineId, ExportFormat format): Path`
        - [x] Reads all segment files in order
        - [x] For CSV/TSV/JSON: streams segments into final file (concatenation)
        - [x] For Excel: opens each segment workbook, copies sheets into master workbook (see note)
    - [x] `deletePipelineDirectory(Long userId, Long pipelineId): void`
    - [x] `getFileSize(Long userId, Long pipelineId, ExportFormat format): Long`
    - [x] `validateFileExists(Long userId, Long pipelineId, ExportFormat format): boolean`

### Backend — Format Writers

- [x] `ExportFormatWriter` interface:
    - [x] `void writeHeader(List<String> fields, OutputStream out) throws IOException`
    - [x] `void writeRow(Map<String, Object> row, List<String> fields, OutputStream out) throws IOException`
    - [x] `void close(OutputStream out) throws IOException`
    - [x] `String getFileExtension()` Moved to ExportFormat enum
    - [x] `String getContentType()` Moved to ExportFormat enum
- [x] `CsvExportWriter` — Apache Commons CSV, RFC 4180, UTF-8 BOM
- [x] `TsvExportWriter` — Apache Commons CSV with TSV format, tab delimiter
- [x] `JsonExportWriter` — Jackson `SequenceWriter`, writes `[` then rows as objects, then `]`
- [x] `ExcelExportWriter` — Apache POI SXSSF (streaming), auto-size columns, freeze pane
- [x] `ExportWriterFactory` — `getWriter(ExportFormat): ExportFormatWriter`

### Backend — Spring Batch Job Configuration

- [x] `ExportJobConfig` (`batch/export/`):
    - [x] Job name: `exportPipelineJob`
    - [x] Step 1: `validateAndEstimateStep` (Tasklet)
        - [x] Reads `filterJson` from job parameters
        - [x] Calls `GeneService.count()` with specification to get estimated rows
        - [x] If estimated rows == 0: fail job with exit code `NO_DATA`
        - [x] If estimated rows > 1,000,000: log warning but continue
        - [x] Updates `ExportPipeline.estimatedRows` and `status = RUNNING`
  - [x] Step 2: `exportChunkStep` (chunk-oriented)
      - [x] Chunk size: 500 (configurable via `app.export.chunk-size`)
      - [x] Reader: `ExportItemReader` (see below)
      - [x] Processor: `ExportItemProcessor` — `ProteinEntry` → `Map<String, Object>`
      - [x] Writer: `ExportItemWriter` — writes to segment files
      - [x] Listener: `ChunkListener` updates `ExportJobExecution.chunksProcessed`
    - [X] Step 3: `assembleAndFinalizeStep` (Tasklet)
        - [X] Calls `ExportFileStorageService.assembleSegments()`
        - [X] Updates `ExportPipeline` with `filePath`, `fileSizeBytes`, `actualRows`, `status = COMPLETED`
        - [X] Cleans up segment files
    - [x] Job listener: `ExportJobListener` (implements `JobExecutionListener`)
        - [x] `beforeJob`: set `startedAt = NOW()`
        - [x] `afterJob`: if FAILED, set `status = FAILED`, populate `errorMessage`, cleanup segments
- [x] Job parameters:
    - [x] `pipelineId` (Long)
    - [x] `userId` (Long)
    - [x] `format` (String)
    - [x] `fieldSchema` (JSON string)
    - [x] `filterJson` (JSON string)

### Backend — Batch Components

- [x] `ExportItemReader` (`batch/export/`):
    - [x] Extends `JpaPagingItemReader<ProteinEntry>` for Postgres provider
    - [x] For UniProt provider: implements `ItemReader<ProteinSummaryDto>` with cursor-based pagination via
      `UniprotKbRestService`
    - [x] Applies `GeneSpecification` from deserialized `filterJson`
    - [x] Page size = chunk size
    - [x] `read()` returns null when no more data
- [x] `ExportItemProcessor` (`batch/export/`):
    - [x] `process(ProteinEntry protein): Map<String, Object>`
    - [x] Extracts only the fields listed in `fieldSchema` from the entity
    - [x] Handles nested collections:
        - [x] `keywords` → comma-separated string or JSON array (depending on format)
        - [x] `goTerms` → list of `goId`
        - [x] `features` → count or list of `featureType`
        - [x] `crossReferences` → count or list of `source:identifier`
        - [x] `comments` → list of `commentType: text`
        - [x] `publications` → count or list of `pubmedId`
        - [x] `hostOrganisms` → count or list of `name`
    - [x] Null-safe: missing fields render as empty string/0/null
- [x] `ExportItemWriter` (`batch/export/`):
    - [x] `write(Chunk<? extends Map<String, Object>> chunk)` exists in `writer/ExportItemWriter`.
    - [x] Opens one segment file for each non-empty chunk and delegates its header and rows to `ExportFormatWriter`.
    - [x] Finalizes the format writer and closes the segment stream after each chunk.
    - [x] Persist and restore the segment index through `ExecutionContext`; existing committed segments are skipped
      after a restart.
    - [x] Guarantee directory initialization from the explicit `ItemStream#open` lifecycle contract.
    - [x] Use a lossless XLSX strategy by completely merging all SXSSF chunk workbooks into one final workbook and
      closing SXSSF resources.
    - [x] Ensure writer state is cleaned up on write/finalization failure and delete incomplete segments.

### Backend — Service Layer

- [x] `ExportPipelineService` (`service/export/`):
    - [x] `createPipeline(ExportPipelineCreateRequest request, AppUser user): ExportPipelineResponse`
        - [x] Validates filter yields > 0 rows (pre-check via `GeneService.count()`) **Duplicated from
          validateAndEstimateStep**
        - [x] Persists pipeline with status = QUEUED
        - [x] Launches Spring Batch job asynchronously via `JobLauncher.run()`
        - [x] Returns response immediately (HTTP 202)
  - [x] `listPipelines(ExportStatus status, Pageable pageable, AppUser user): Page<ExportPipelineResponse>`
      - [x] Filters by user + status (optional) + not deleted
  - [x] `getPipelineStatus(Long pipelineId, AppUser user): ExportJobStatusResponse`
      - [x] Reads `ExportPipeline` + `ExportJobExecution` for progress
      - [x] Calculates `progressPercent = (chunksProcessed / chunksTotal) * 100`
      - [x] If COMPLETED/FAILED, returns final state
    - [x] `getDownloadUrl(Long pipelineId, AppUser user): DownloadUrlDto`
        - [x] Verifies ownership
        - [x] Verifies status = COMPLETED
        - [x] Returns direct download URL: `/api/exports/pipelines/{id}/download-file` (streamed)
    - [x] `retryPipeline(Long pipelineId, AppUser user): ExportPipelineResponse`
        - [x] Clones existing pipeline config, resets status to QUEUED, launches new job
    - [x] `deletePipeline(Long pipelineId, AppUser user): void`
        - [x] Soft delete: sets `deletedAt = NOW()`
        - [x] If job is RUNNING, calls `JobOperator.stop()` first
        - [x] Schedules physical file deletion after 30 days // Configurable
    - [x] `getAvailableFields(): List<ExportFieldSchemaDto>`
        - [x] Returns all possible export fields with metadata for the field picker

### Backend — Controller

- [x] `ExportPipelineController` (`controller/`):
    - [x] `POST /api/exports/pipelines` → `201 Created` with `ExportPipelineResponse`
        - [x] `@Valid @RequestBody ExportPipelineCreateRequest`
        - [x] Returns immediately (async); body includes pipelineId for polling
    - [x] `GET /api/exports/pipelines` → `200 OK` with `PagedResponse<ExportPipelineResponse>`
        - [x] Query param: `status` (optional filter)
        - [x] Query param: `page`, `size` (max 50)
    - [x] `GET /api/exports/pipelines/{id}` → `200 OK` with `ExportPipelineResponse`
        - [x] Returns full pipeline details
    - [x] `GET /api/exports/pipelines/{id}/status` → `200 OK` with `ExportJobStatusResponse`
        - [x] Frontend polls this every 3 seconds
    - [x] `GET /api/exports/pipelines/{id}/download` → `200 OK` with `DownloadUrlDto`
        - [x] Returns metadata + presigned/direct URL
    - [x] `GET /api/exports/pipelines/{id}/download-file` → streams file bytes
        - [x] `Content-Type` from `ExportFormatWriter.getContentType()`
        - [x] `Content-Disposition: attachment; filename="..."`
        - [x] Streams via `InputStreamResource` to avoid loading file in memory
    - [x] `POST /api/exports/pipelines/{id}/retry` → `202 Accepted`
    - [x] `DELETE /api/exports/pipelines/{id}` → `204 No Content`
    - [x] `GET /api/exports/fields` → `200 OK` with `List<ExportFieldSchemaDto>`
        - [x] Returns available fields for the field picker
    - [x] Error responses:
        - [x] `400` — validation failure, 0-row filter
        - [x] `401` — missing JWT
        - [x] `403` — pipeline belongs to another user
        - [x] `404` — pipeline not found
        - [x] `409` — pipeline not in a retryable state
        - [x] `410` — file expired (deleted after retention)

### Backend — Audit & Cleanup

- [ ] `ExportPipelineAuditListener`:
    - [ ] Records `EXPORT_PIPELINE_CREATED`, `EXPORT_PIPELINE_COMPLETED`, `EXPORT_PIPELINE_FAILED` in `audit_log`
      (reuses OPS-001)
- [x] `ExportCleanupJob` (`@Scheduled(cron = "0 0 2 * * SUN")`):
    - [x] Finds pipelines with `deletedAt < NOW() - INTERVAL '30 days'`
    - [x] Deletes physical files via `ExportFileStorageService`
    - [x] Hard-deletes DB records
    - [x] Logs count of cleaned records

### Frontend — Models (`core/models/export-pipeline.model.ts`)

- [x] `ExportPipeline`:
    - [x] `id: number`, `name: string`, `description?: string`, `format: ExportFormat`
    - [x] `fieldSchema: string[]`, `status: ExportStatus`, `estimatedRows?: number`, `actualRows?: number`
    - [x] `fileSizeBytes?: number`, `errorMessage?: string`, `createdAt: string`, `completedAt?: string`
- [x] `ExportPipelineCreateRequest`:
    - [x] `name: string`, `description?: string`, `filter: GeneSearchRequest`, `format: ExportFormat`,
      `fieldSchema: string[]`
- [x] `ExportJobStatus`:
    - [x] `pipelineId: number`, `status: ExportStatus`, `progressPercent: number`, `chunksProcessed?: number`,
      `chunksTotal?: number`, `currentStep?: string`
- [x] `ExportFieldSchema`:
    - [x] `fieldName: string`, `displayName: string`, `dataType: 'STRING' | 'NUMBER' | 'BOOLEAN' | 'DATE' | 'ARRAY'`,
      `description: string`
- [x] `DownloadUrl`:
    - [x] `downloadUrl: string`, `filename: string`, `fileSizeBytes: number`, `contentType: string`
- [x] `ExportFormat` — enum: `'CSV' | 'TSV' | 'JSON' | 'EXCEL'`
- [x] `ExportStatus` — enum: `'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED'`

### Frontend — Service (`features/export/export-pipeline.service.ts`)

- [x] `createPipeline(request: ExportPipelineCreateRequest): Observable<ExportPipeline>`
- [x] `listPipelines(status?: ExportStatus, page?: number, size?: number): Observable<PagedResponse<ExportPipeline>>`
- [x] `getPipeline(id: number): Observable<ExportPipeline>`
- [x] `getStatus(id: number): Observable<ExportJobStatus>`
- [x] `getDownloadUrl(id: number): Observable<DownloadUrl>`
- [x] `downloadFile(id: number): Observable<Blob>` — calls `/download-file`
- [x] `retryPipeline(id: number): Observable<ExportPipeline>`
- [x] `deletePipeline(id: number): Observable<void>`
- [x] `getAvailableFields(): Observable<ExportFieldSchema[]>`
- [x] Status polling is owned by the component-scoped `ExportPipelineListStore`, using `getStatus()` every 3 seconds
  for visible QUEUED/RUNNING jobs; all terminal states stop polling. No shared service subscription is retained.

### Frontend — `ExportPipelineWizardComponent` (`features/export/export-pipeline-wizard/`)

- [x] `export-pipeline-wizard.component.ts` — `ChangeDetectionStrategy.OnPush`, standalone, `MatDialog` or route-based
- [x] Stepper (Angular Material `mat-stepper`):
    - [ ] **Step 1 — Filter Review:**
        - [x] Displays current `GenesStore` state as read-only chips (with an unfiltered-search empty state)
        - [x] Button: "Save this filter" → reuses FILTER-001 `SaveFiltersDialogComponent` and
          `SavedFiltersService.createSavedFilter({name, filterJson})`, preserving the reviewed snapshot and existing
          success/error snackbars; cancellation leaves the wizard unchanged
        - [x] Shows estimated row count (calls `GeneService.count()` with current filters)
        - [x] Validation: if count == 0, disable next step
  - [x] **Step 2 — Field Selection:**
      - [x] Toggle: "All Fields" / "Custom Fields"
      - [x] If Custom: `<app-field-picker>` dual-list component
      - [x] If All: all fields pre-selected, picker hidden
  - [x] **Step 3 — Format Selection:**
      - [x] Radio group: CSV, TSV, JSON, Excel
      - [x] Each option shows icon + brief description + estimated file size hint
      - [x] Default: CSV
    - [x] **Step 4 — Summary & Confirm:**
        - [x] Name input (default: `Export_${date}`)
        - [x] Description textarea (optional)
        - [x] Summary card: filter count, format, field count, estimated rows, estimated size
        - [x] "Create & Run" button (primary) + "Cancel" button
- [x] Outputs:
    - [x] `pipelineCreated = output<ExportPipeline>()`

### Frontend — `FieldPickerComponent` (`shared/components/field-picker/`)

- [x] `field-picker.component.ts` — `ChangeDetectionStrategy.OnPush`, standalone, reusable
- [x] `field-picker.component.html` — external template
- [x] Inputs:
    - [x] `availableFields: ExportFieldSchema[]`
    - [x] `selectedFields: string[]` (two-way binding via `selectedFieldsChange`)
- [x] Layout:
  ```
  ┌─ Available Fields ──────┬─ Selected Fields ───────┐
  │ [🔍 Search...]          │ [🔍 Search...]          │
  │                         │                         │
  │ □ accession             │ ☰ accession        [×]  │
  │ □ entryName             │ ☰ geneNamePrimary  [×]  │
  │ □ proteinFullName       │ ☰ organismName     [×]  │
  │ ...                     │ ...                     │
  │                         │                         │
  │ [► Add Selected]        │ [◄ Remove Selected]     │
  └─────────────────────────┴─────────────────────────┘
  ```
- [x] Features:
    - [x] Checkbox multi-select in Available list
    - [x] Drag-and-drop reordering in Selected list (Angular CDK `drag-drop`)
    - [x] Search filters both lists
    - [x] "Add All" / "Remove All" buttons
    - [x] Selected count badge: "23 fields selected"
    - [x] Validation: minimum 1 field selected
- [x] Accessibility:
    - [x] `aria-label` on each list
    - [x] Keyboard: arrow keys navigate, Space toggles selection, Enter moves item

### Frontend — `ExportPipelineListComponent` (`features/export/export-pipeline-list/`)

- [x] `export-pipeline-list.component.ts` — `ChangeDetectionStrategy.OnPush`, standalone
- [x] `export-pipeline-list.component.html` — external template with typed, immutable row view models
- [x] `export-pipeline-list.component.scss` — import history card/table styling and design system tokens
- [x] Layout:
    - [x] Page header: "Export Pipelines" + "New Export" link to Gene Explorer (the wizard requires its search context)
    - [x] Filter bar: keyboard-accessible status chips (All / Queued / Running / Completed / Failed / Cancelled)
    - [x] Table columns: Name | Format | Rows | Size | Status | Created | Actions
    - [x] Status column: colored badge with icon
        - [x] QUEUED → `hourglass_empty` icon, gray
        - [x] RUNNING → `sync` animated icon, blue (respects reduced-motion preference)
        - [x] COMPLETED → `check_circle` icon, green
        - [x] FAILED → `error` icon, red
        - [x] CANCELLED → `cancel` icon, orange
    - [x] Actions column:
        - [x] COMPLETED → authenticated Blob download with server-provided filename and object URL cleanup
        - [x] FAILED → Retry button (warn icon) + error tooltip
        - [x] All → Delete button (trash icon, shared confirmation dialog)
    - [x] Progress bar for RUNNING pipelines (indeterminate or determinate)
    - [x] Server pagination, filter/page request cancellation, duplicate-action protection and last-page correction
- [x] Polling in feature-scoped `ExportPipelineListStore`:
    - [x] `effect()` polls all visible QUEUED/RUNNING pipelines every 3 seconds without overlapping requests
    - [x] Updates signals; refreshes terminal metadata and filtered lists when jobs change status
    - [x] Auto-stops on terminal states, page/filter changes and destruction; failed polls retry with deduplicated toasts
- [x] Empty state: "No export pipelines yet. Create your first export from the Gene Explorer."
- [x] Error state: inline retry for list failures; toast on failed retry, delete or download

### Frontend — Integration Points

- [x] Add "Export via Pipeline" button to `GenesPageComponent` toolbar (next to existing "Export CSV")
    - [x] Opens `ExportPipelineWizardComponent` with current filters pre-populated
- [x] Add "Export Pipelines" route `/exports` to main navigation (behind `authGuard`)
- [x] Add "Export History" quick link in user profile dropdown
- [x] When pipeline completes, show toast notification (if user is on any page)
    - [x] Uses `MatSnackBar` with action button "View"

### Tests — Backend

- [x] `ExportFileStorageServiceTest`:
    - [x] `createPipelineDirectory_createsExpectedStructure`
    - [x] `assembleSegments_concatenatesCsvFiles`
    - [x] `deletePipelineDirectory_removesAllFiles`
- [x] `CsvExportWriterTest`:
    - [x] Header and UTF-8 BOM behavior covered by `ExportWritersTest`.
  - [x] `writeRow_escapesCommasAndQuotes`
  - [x] Preserve the caller-selected `fieldSchema` order using an ordered list.
- [x] `ExcelExportWriterTest`:
    - [x] Single-workbook rows, headers and typed cells covered by `ExportWritersTest`.
    - [x] Multi-chunk XLSX export retains rows from every chunk.
  - [x] Workbook finalization flushes and disposes SXSSF resources.
- [x] `ExportItemWriterTest`:
    - [x] Writes ordered headers and rows into sequential chunk segments.
    - [x] Restarts without overwriting committed segments or mixing outputs from executions.
    - [x] Cleans up writer state after an I/O failure.
- [x] `SegmentAssemblyTest`:
    - [x] CSV supports quoted fields containing line breaks and retains RFC 4180-compatible line endings.
    - [x] CSV/TSV/JSON assembly remains memory-bounded for large segments.
    - [x] Multiple XLSX chunks are assembled without data loss.
- [x] `ExportItemProcessorTest`:
    - [x] `process_extractsSelectedFields`
    - [x] `process_handlesNullCollections`
    - [x] `process_mapsNestedObjects`
- [x] `ExportPipelineServiceTest`:
    - [x] `createPipeline_validRequest_returnsQueuedPipeline`
    - [x] `createPipeline_zeroRows_throws`
    - [x] `getDownloadUrl_completedPipeline_returnsUrl`
    - [x] `getDownloadUrl_incompletePipeline_throws`
    - [x] `retryPipeline_failedPipeline_requeues`
    - [x] `deletePipeline_softDeletesAndStopsJob`
- [x] `ExportPipelineControllerIntegrationTest`:
    - [x] `POST /api/exports/pipelines` → `201`
    - [x] `GET /api/exports/pipelines` → `200` paginated
    - [x] `GET /api/exports/pipelines/{id}/status` → `200` with progress
    - [x] `GET /api/exports/pipelines/{id}/download-file` → streams file
    - [x] `DELETE /api/exports/pipelines/{id}` → `204`
    - [x] `POST /api/exports/pipelines` with 0-row filter → `400`

### Tests — Frontend

- [x] `ExportPipelineWizardComponent` unit tests:
    - [x] Stepper advances through all 4 steps
    - [x] Step 1 disables next if row count is 0
    - [x] Step 3 shows field picker only for Custom Fields
  - [x] Step 4 summary reflects selections (including zero/all/custom fields and live chips/rows/format/size)
  - [x] Emits `pipelineCreated` and closes with the service result on successful confirm; mocked-stream tests also
    cover binding/defaults/limits, invalid forms, exact payloads, omitted description, busy duplicate prevention,
    final-step gating, retryable errors, cancellation and destruction cleanup
- [x] `FieldPickerComponent` unit tests:
    - [x] Moving field updates selected list
    - [x] Drag-and-drop reorders selected fields
    - [x] Search filters available fields
    - [x] Validation fails with 0 selected fields
- [x] `ExportPipelineListComponent` unit tests (Vitest):
    - [x] Lists pipelines from service, preserving zero values
    - [x] Shows correct status badge per state
    - [x] Polls queued/running jobs, updates progress, refreshes terminal metadata and tears down requests
    - [x] Download button enabled only for COMPLETED; Blob download and URL cleanup covered
    - [x] Retry button calls service on FAILED; duplicate requests and failures covered
    - [x] Server pagination, keyboard filters, stale-request cancellation, empty/error states and confirmed deletion covered
- [x] `ExportPipelineService` unit tests (`provideHttpClientTesting()`):
    - [ ] `createPipeline` sends POST with correct body
    - [x] Polling until terminal state covered through the feature-scoped store tests
    - [x] `downloadFile` requests Blob decoding; JSON and non-JSON HTTP failure bodies covered
    - [x] `listPipelines` sends status and pagination query parameters

Validation: `npm test -- --include='src/app/features/export/**/*.spec.ts'` — 148 tests passed.

### General

- [ ] No `ngClass` / `ngStyle` — `class` / `style` bindings only
- [ ] Native control flow (`@if`, `@for`, `@defer`)
- [ ] `ChangeDetectionStrategy.OnPush` on all new components
- [ ] AXE checks pass (stepper has `aria-label`, field picker has `aria-live` for selection changes)
- [ ] Code reviewed
- [ ] Coverage ≥ 80 % (JaCoCo + Jest)

---

## Risk Register

| ID | Risk                                                     | Probability | Mitigation                                                                                                            |
|----|----------------------------------------------------------|-------------|-----------------------------------------------------------------------------------------------------------------------|
| R1 | Excel SXSSF memory leak on very large files (>500K rows) | Medium      | Cap Excel exports at 500K rows; recommend CSV/JSON for larger sets; document limit                                    |
| R2 | Disk space exhaustion on APP_DIR                         | Medium      | Scheduled cleanup job; monitor disk usage; configurable max retention                                                 |
| R3 | Concurrent pipeline jobs overwhelm database              | Low         | Spring Batch job concurrency limited to 2 export jobs via `SimpleJobLauncher` thread pool; queue remaining            |
| R4 | User deletes pipeline while job is RUNNING               | Low         | `deletePipeline` calls `JobOperator.stop()`; listener handles interrupted state gracefully                            |
| R5 | UniProt API export reader hits rate limits               | Medium      | Add retry with backoff in `UniProtApiExportItemReader`; fallback to error state                                       |
| R6 | File download exposes path traversal                     | Low         | `ExportFileStorageService` validates all paths are within `${APP_DIR}/exports/{userId}/`; controller checks ownership |
| R7 | JSON export of nested arrays produces unwieldy files     | Low         | For JSON format, nested collections are serialized as compact arrays of strings; document schema                      |

---

## Commands

```bash
# Run backend tests
cd backend
./mvnw -Dtest=com.bioinformatics.dashboard.export.*Test test

# Run frontend tests
cd frontend
ng test --include='**/export-*/*'

# Verify export directory structure
ls -la ${APP_DIR}/exports/

# Trigger manual cleanup (for testing)
curl -X POST http://localhost:8080/api/admin/exports/cleanup   -H "Authorization: Bearer $ADMIN_TOKEN"
```
