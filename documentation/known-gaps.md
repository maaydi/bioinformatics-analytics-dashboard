# Known gaps

[Developer home](README.md) | [Ticket workflow](constitution.md#ticket-workflow)

Defects and unfinished work found in the current code, ready to be planned. This is the only list: service pages link here.

- **Priority** is a proposal: **P1** wrong data or security, **P2** users see wrong behavior, **P3** cleanup.
- **Evidence:** *run* means reproduced by running the compiled classes, *test* means an existing test asserts it, *code* means found by reading the code. Reproduce *code* items before fixing them.

## Backlog

| ID | Area | Gap | Priority | Evidence | Ticket |
|---|---|---|---|---|---|
| [GAP-01](#gap-01) | Import | Entries with several `AC` lines get the wrong accession | P1 | run | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-13](#gap-13) | Import | One keyword is stored many times, once per evidence tag | P1 | run | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-14](#gap-14) | Import | GO terms from `.dat` files are stored as cross-references | P1 | run | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-16](#gap-16) | Import | One entry rejected by the database fails the whole file import | P1 | run | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-05](#gap-05) | Import | TSV files are accepted but never imported | P2 | run | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-15](#gap-15) | Import, frontend | The import strategy is always "overwrite", but existing proteins are never overwritten | P2 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-06](#gap-06) | Analytics, gene | Cached results stay stale for up to 6 hours after an import | P2 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-07](#gap-07) | Gene, frontend | CSV export endpoint is a stub | P3 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-08](#gap-08) | Several | Client mistakes return `500` instead of `4xx` | P2 | mixed | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-09](#gap-09) | Analytics | A failed view refresh is never retried | P2 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-10](#gap-10) | Export | One setting controls both cleanup age and frequency | P3 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-11](#gap-11) | Tooling | Helper scripts and config guide are outdated | P3 | code | [FIX-001](implementation/FIX-001/overview.md) |
| [GAP-12](#gap-12) | All | Code comments cite documentation sections that moved | P3 | code | [FIX-001](implementation/FIX-001/overview.md) |

**Planning notes**

- All current gaps are planned in [FIX-001](implementation/FIX-001/plan.md), with the order of work and the [open decisions](implementation/FIX-001/analyse.md).
- Fix GAP-01, GAP-13, and GAP-14 before the first import on the new database. The next deployment starts empty, so no cleanup of old rows is planned. Data imported before these fixes must be imported again.
- [ARCH-002](implementation/ARCH-002/plan.md) will rework import writes (P5) and analytics refresh (P6), which overlaps with GAP-06, GAP-09, and GAP-16.

**Workflow.** When you plan a gap, create its [ticket folder](constitution.md#ticket-workflow) and put the ticket ID in the table. When it is fixed, remove the entry here and update the affected pages. Do not reuse IDs.

## Details

<a name="gap-01"></a>

### GAP-01: Wrong accession for entries with several AC lines

- **Problem:** the handler runs once per `AC` line and overwrites the accession each time. The entry is stored under the first accession of its last `AC` line, not its primary accession.
- **Impact:** wrong catalog key, so lookup by the primary accession fails and duplicate detection is unreliable. Rows already imported may be affected.
- **Start at:** [AccessionNumberProcessor](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/fileloader/processor/handler/AccessionNumberProcessor.java)
- **Done when:** only the first accession of the first `AC` line is used, and a test covers a record with two `AC` lines.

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
| Upload without `file` or `strategy` | `400` | test, which asserts the current `5xx` |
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

<a name="gap-13"></a>

### GAP-13: Keywords are duplicated by their evidence tags

- **Problem:** in `.dat` files, UniProt can add evidence to a keyword. The parser keeps that text as part of the name, and splits it when it wraps to the next line. The unique constraint on `keyword.name` does not help, because the names differ.

  | Line in the file | Stored today | Expected |
  |---|---|---|
  | `KW   Kinase.` | `Kinase` | `Kinase` |
  | `KW   Kinase {ECO:0000256|ARBA:ARBA00022777};` | `Kinase {ECO:0000256|ARBA:ARBA00022777}` | `Kinase` |
  | `KW   ATP-binding {ECO:0000256|ARBA:ARBA00022840,` then `KW   ECO:0000256|PROSITE-ProRule:PRU10141};` | Two rows: `ATP-binding {ECO:...,` and `ECO:...}` | `ATP-binding` |

- **Impact:** the `keyword` table grows with near-duplicates, keyword counts in analytics are split across them, and autocomplete suggests them. Remote imports are not affected: UniProt sends the clean name separately.
- **Start at:** [KeywordsProcessor](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/fileloader/processor/handler/KeywordsProcessor.java), [KeywordResolver](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/resolver/KeywordResolver.java)
- **Done when:**
  - all `KW` lines of an entry are joined, evidence is removed, and names are trimmed before lookup;
  - tests cover one tag, several tags, and a tag wrapped over two lines.

<a name="gap-14"></a>

### GAP-14: GO terms from .dat files are not stored as GO terms

- **Problem:** the `DR   GO; ...` lines are saved as `cross_reference` rows, one per protein and term. `go_term` and `protein_go_term` stay empty for file imports. Remote imports fill them correctly. In both cases, `protein_go_term.evidence_code` is never set.
- **Impact:** the same GO term is repeated for every protein that has it, GO filters do not find proteins imported from a file, and the result depends on how a protein was imported.
- **Start at:** [CrossReferencesProcessor](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/fileloader/processor/handler/CrossReferencesProcessor.java), [GoTermResolver](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/resolver/GoTermResolver.java)
- **Done when:**
  - file and remote imports of the same protein produce the same GO terms, and no GO cross-references;
  - `evidence_code` is stored for both, and shown in the "Evidence Code" column of the protein page. That column exists today but is always empty, because the gene API does not return the value.

<a name="gap-15"></a>

### GAP-15: The import strategy has no real effect

- **Problem:**
  - Angular always sends `strategy=OVERWRITE`. The user cannot see or change it.
  - The backend also accepts `APPEND` or any other text, but uses the value only to name the uploaded file and to fill the job record.
  - Whatever the value, proteins already in the catalog are **skipped**. Jobs are recorded as `OVERWRITE` although nothing is overwritten.
- **Impact:** an admin who imports a newer UniProt release gets a completed job, but existing proteins keep their old data. The original [backlog](plan.md) asked for them to be updated.
- **Start at:** `triggerImport` in [import-admin.service.ts](../frontend/src/app/features/import-admin/import-admin.service.ts), `saveImportFile` in [ImportService](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/service/ImportService.java)
- **Decision (2026-12-23): remove the strategy.** There is one fixed policy, shown on the import page. Existing proteins are skipped today, and will be merged once [ARCH-002](implementation/ARCH-002/plan.md) is delivered.
  - *Rejected:* letting the user choose between "Add new only" and "Add new and update existing". It needs update logic in import that ARCH-002 would then replace.
- **Also check:** with `OVERWRITE`, the file is stored under the name sent by the client, without checking that it stays inside the upload folder. A server-generated name removes that risk and also avoids replacing an earlier file with the same name.
- **Done when:**
  - `strategy` is removed from the Angular call, the endpoint, the job record, and the tests;
  - uploads are stored under a server-generated name, and the original name is kept for display;
  - the import page says what happens to proteins that already exist, and the job reports how many were skipped.

<a name="gap-16"></a>

### GAP-16: One rejected entry fails the whole file import

- **Problem:** when the database rejects an entry, its chunk is rolled back and each entry is written again on its own. The entries still have the IDs from the first attempt, so Hibernate treats them as updates, and all of them fail. The job then ends as failed.
- **Impact:** the skip limit (`APP_BATCH_SKIP_LIMIT`) does not work for database errors. One bad entry stops the import, and the valid entries of its chunk are not stored.
- **Start at:** [ProteinAggregateItemWriter](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/writer/ProteinAggregateItemWriter.java), `uniProtImportStep` in [UniProtImportJobConfig](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/fileloader/UniProtImportJobConfig.java)
- **Also check:** the one-by-one writes share a transaction, so a rejected entry must not cancel the others.
- **Done when:** importing three entries, one of them rejected by the database, stores the other two and reports one skipped.
