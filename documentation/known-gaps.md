# Known gaps

[Developer home](README.md) | [Ticket workflow](constitution.md#ticket-workflow)

Defects and unfinished work found in the current code, ready to be planned. This is the only list: service pages link here.

- **Priority** is a proposal: **P1** wrong data or security, **P2** users see wrong behavior, **P3** cleanup.
- **Evidence:** *run* means reproduced by running the compiled classes, *test* means an existing test asserts it, *code* means found by reading the code. Reproduce *code* items before fixing them.

## Backlog

| ID | Area | Gap | Priority | Evidence | Ticket |
|---|---|---|---|---|---|
| [GAP-18](#gap-18) | Import | A completed import can show less than 100% | P3 | code | Not planned |
| [GAP-19](#gap-19) | Several | More client mistakes return `500` instead of `4xx` | P3 | mixed | Not planned |
| [GAP-21](#gap-21) | Export | An export can start before it is saved | P2 | code | Not planned |
| [GAP-22](#gap-22) | Export | A failed export does not show the real reason | P3 | run | Not planned |
| [GAP-23](#gap-23) | Export, search | A feature or GO aspect filter can drop most of an export | P1 | run | Not planned |

**Planning notes**

- Data imported before the phase 1 fixes of [FIX-001](implementation/FIX-001/plan.md) (2026-12-23) can have wrong accessions, keywords, and GO terms, and must be imported again. No cleanup of old rows is planned.
- [ARCH-002](implementation/ARCH-002/plan.md) will rework import writes (P5) and analytics refresh (P6), and will replace the consumers that refresh the views and clear the caches.

**Workflow.** When you plan a gap, create its [ticket folder](constitution.md#ticket-workflow) and put the ticket ID in the table. When it is fixed, remove the entry here and update the affected pages. Do not reuse IDs.

## Details

<a name="gap-18"></a>

### GAP-18: Completed imports can show less than 100%

- **Problem:** progress is the number of stored proteins divided by the number of entries in the file. Skipped entries are not counted.
- **Impact:** an import where every protein already exists ends as `COMPLETED` with 0%.
- **Start at:** `calculateProgress` in [ImportJobMapper](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/mapper/ImportJobMapper.java)
- **Done when:** a completed job shows 100%, and skipped entries count as processed while a job runs.

<a name="gap-19"></a>

### GAP-19: More client mistakes return 500

Found while fixing GAP-08, which covered six other requests.

| Request | Expected | Evidence |
|---|---|---|
| Malformed JSON body | `400` | test, which asserts the current `500` |
| Path or query value of the wrong type, such as a text ID | `400` | test, which asserts the current `500` |
| Gene list with an unknown `sort` field | `400` | test, which asserts the current `5xx` |
| Missing query parameter, such as `filterId` | `400` | code |
| Remote import with another user's filter | `403` | code |
| Unknown URL, or a known URL with the wrong method | `404` or `405` | run, returned `500` |

- **Impact:** same as GAP-08: no useful message for the user, and client mistakes look like server failures in monitoring.
- **Start at:** [GlobalExceptionHandler](../backend/libs/common-starter/src/main/java/com/bioinformatics/common/exception/GlobalExceptionHandler.java), [SavedFilterControllerTest](../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/savedfilter/controller/SavedFilterControllerTest.java)
- **Done when:** each row returns the expected status and has a controller test.

<a name="gap-21"></a>

### GAP-21: An export can start before it is saved

- **Problem:** the job starts in another thread while the transaction that saves the pipeline is still open. If the job is faster, it does not find the pipeline.
- **Impact:** the export fails, or its status is not updated. It did not happen in the tests.
- **Start at:** `createPipeline` in [ExportPipelineService](../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/service/ExportPipelineService.java)
- **Done when:** the job starts after the transaction is committed.

<a name="gap-22"></a>

### GAP-22: Failed exports do not show the real reason

- **Problem:** the pipeline stores the message of the outer exception. When the UniProt API fails halfway, the user sees "Unable to process chunk".
- **Impact:** users cannot tell a temporary UniProt problem from a bad request.
- **Start at:** `extractFailureMessage` in [ExportJobLifecycleListener](../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/listener/ExportJobLifecycleListener.java)
- **Done when:** the message names the cause, without internal details such as SQL.

<a name="gap-23"></a>

### GAP-23: Feature and GO aspect filters count a protein several times

- **Problem:** `featureType` and `goAspect` join another table without `distinct`, so a protein with two matching features gives two rows. Hibernate removes the copies from a page, and the page is then shorter than asked. Spring Data takes a short page for the last one.
- **Impact:** the export stops reading at the first short page, without an error. Reproduced with the export reader on PostgreSQL for `featureType`: 3 matching proteins with 2 features each, read in pages of 2, give 1 protein. `goAspect` was not run. The row count can be too high. The gene search uses the same filters, so it probably has wrong pages and totals too (from the code, not run).
- **Start at:** `featureType` and `goAspect` in both copies of `GeneSpecification`: [common-starter](../backend/libs/common-starter/src/main/java/com/bioinformatics/common/gene/specification/GeneSpecification.java) for the export, [gene-service](../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/specification/GeneSpecification.java) for the search and the count
- **Done when:** both filters return and count each protein once, and tests with several matching features per protein cover the export and the search.
