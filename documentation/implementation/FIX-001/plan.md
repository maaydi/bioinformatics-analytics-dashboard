# FIX-001: Implementation plan

[Overview](overview.md) | [Open decisions](analyse.md) | [Known gaps](../../known-gaps.md)

**Status:** `done`. Work in phase order. Each phase can be reviewed and released on its own.

Phase 1 must be finished before the first import on the new database, and it is (2026-12-23). There is no cleanup of older rows ([Q2](analyse.md)).

## Phase 1: Import data

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 1.1 | Use only the first accession of the first `AC` line | GAP-01 | AC-1 | | `done` |
| 1.2 | Join the `KW` lines, remove evidence tags, trim names | GAP-13 | AC-2 | | `done` |
| 1.3 | Turn `DR   GO;` lines into GO terms, not cross-references. Store the evidence code for file and remote imports, and return it in the gene API | GAP-14 | AC-3, AC-17 | | `done` |
| 1.4 | Reload the lookups when a job starts. Save new keywords and GO terms in their own transaction | GAP-04 | AC-5 | | `done` |
| 1.5 | Gene-service migration for existing duplicates | GAP-13, GAP-14 | AC-4 | | `dropped` (Q2) |
| 1.6 | Correct proteins stored under a wrong accession | GAP-01 | AC-1 | | `dropped` (Q2) |
| 1.7 | Skip an entry rejected by the database, keep the others | GAP-16 | AC-18 | | `done` |

**Tests:** a sample `.dat` file with two `AC` lines, a wrapped keyword tag, and GO lines; an import with one entry that the database rejects. Extend `ImportRetryIntegrationTest`, which runs the real job.

## Phase 2: Import options

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 2.1 | Remove `strategy` from the endpoint, job record, Angular call, and tests. Drop its column with an import-service migration | GAP-15 | AC-6 | | `done` |
| 2.2 | Store uploads under a server-generated name, keep the original name for display | GAP-15 | AC-7 | | `done` |
| 2.3 | Remove `.tsv` from the accepted types, the UI, and the reader | GAP-05 | AC-9 | | `done` |
| 2.4 | Explain the policy on the import page and report the skipped count | GAP-15 | AC-8 | | `done` |
| 2.5 | Delete the upload of a completed import, and uploads of failed imports after a set time | GAP-17 | AC-19 | 2.2 | `done` |

**Tests:** controller tests for a refused type and for a file name containing `../`; Angular tests for the import page.

## Phase 3: Fresh results and correct errors

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 3.1 | Clear analytics caches after the refresh, and gene caches after an import | GAP-06 | AC-10 | | `done` |
| 3.2 | Do not acknowledge a failed refresh. Remove the unused `@Async` | GAP-09 | AC-11 | | `done` |
| 3.3 | Return the expected status for each request in GAP-08 | GAP-08 | AC-12 | 2.1 | `done` |

**Tests:** cached data before and after an import event; a refresh that fails and then succeeds; one controller test per row of GAP-08.

## Phase 4: Cleanup

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 4.1 | Remove the CSV export stub and its Angular method | GAP-07 | AC-13 | Q7 | `done` |
| 4.2 | Give export cleanup its own schedule setting, and catch missed deletions | GAP-10 | AC-14 | | `done` |
| 4.3 | Fix or delete the old scripts, update the config guide | GAP-11 | AC-15 | Q8 | `done` |
| 4.4 | Update code comments that cite moved sections | GAP-12 | AC-16 | | `done` |

## Phase 5: Found while testing

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 5.1 | Read the pages of a catalog export in ID order | GAP-20 | AC-20 | | `done` |
| 5.2 | Filter on features, GO aspect, and keywords without joining rows | GAP-23 | AC-21 | | `done` |

**Tests:** a real export job during which a protein is updated between two pages. Exports, searches, and filtered analytics on PostgreSQL with several matches per protein.

## Phase 6: Same data from file and remote imports

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 6.1 | Read every position format, and keep each note, ID, and evidence with its own feature | GAP-25 | AC-22 | | `done` |
| 6.2 | Read names, genes, and organism from all lines of an entry. Store the same values and feature type codes for remote imports | GAP-26 | AC-23 | 6.1 | `done` |

**Tests:** one class per kind of line, a protein read from both a `.dat` text and a UniProt API response, and an import with the position formats on PostgreSQL.

## Phase 7: Feature filter in UniProt mode

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 7.1 | Accept UniProt names and catalog codes, refuse unknown types, and suggest only names that have feature fields | GAP-28 | AC-24 | 6.2 | `done` |

**Tests:** the filter and its suggestions in both copies, on a short version of the real UniProt field list.

## Phase 8: UniProt feature names in the catalog

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 8.1 | Translate UniProt names and groups to the stored codes in both catalog copies of `GeneSpecification` | GAP-30 | AC-25 | 7.1 | `done` |

**Tests:** the translation of names, groups, and codes; the search, filtered analytics, and export on PostgreSQL with a UniProt name.

## Verification

Add one row per finished task.

| Date | Task | Command or check | Result |
|---|---|---|---|
| 2026-12-23 | 1.4 | `ImportRetryIntegrationTest` before and after the fix | 3 of 3 scenarios failed before, all pass after |
| 2026-12-23 | 1.4 | `mvn -f backend\pom.xml -pl services/import-service -am test` | 119 import-service tests pass |
| 2026-12-23 | 1.7 | `ImportRetryIntegrationTest` (3 entries, one rejected by a real unique-constraint violation on PostgreSQL) before and after the fix | failed before (job `FAILED`, nothing stored), passes after: 2 stored, 1 skipped, job `COMPLETED` |
| 2026-12-23 | 1.7 | `mvn -f backend\pom.xml -pl services/import-service -am test` | 121 import-service tests pass |
| 2026-12-23 | 1.1 | `AccessionNumberProcessorTest` and `ImportRetryIntegrationTest` (entry with two `AC` lines, whose second line starts with the primary accession of the next entry) before and after the fix | both failed before (stored as `A10008`, next entry dropped as duplicate), pass after |
| 2026-12-23 | 1.1 | `mvn -f backend\pom.xml -pl services/import-service -am test` | 123 import-service tests pass |
| 2026-12-23 | 1.2 | `KeywordsProcessorTest` (6 new cases) and `ImportRetryIntegrationTest` (entry with a keyword tag wrapped over two lines) before and after the fix | all 7 failed before (names kept their tags, wrapped tags became extra keywords), pass after |
| 2026-12-23 | 1.2 | `mvn -f backend\pom.xml -pl services/import-service -am test` | 130 import-service tests pass |
| 2026-12-23 | 1.3 | `CrossReferencesProcessorTest` (4), `GoTermResolverTest` (1), `UniProtEntryMapperGoTermTest` (3), `ImportRetryIntegrationTest` (real job: 2 proteins sharing a GO term, different evidence codes), `GeneControllerIntegrationTest` (detail returns `evidenceCode`) before and after the change | all failed or did not compile before, pass after |
| 2026-12-23 | 1.3 | `mvn -f backend\pom.xml -pl libs/common-starter,libs/gene-model-lib,services/gene-service,services/export-service,services/import-service -am test` | all pass: common-starter 193, import-service 136, gene-service 341 |
| 2026-12-23 | 2.1 | `ImportJobMigrationTest` (V1 with a job, then V2 on PostgreSQL), import controller, audit, and service tests | pass |
| 2026-12-23 | 2.2 | `ImportControllerIntegrationTest` (upload named `../../escape.dat`) | pass: stored as `<uuid>.dat` inside the upload folder, shown as `escape.dat` |
| 2026-12-23 | 2.4 | `ImportRetryIntegrationTest` (real job: 1 existing, 1 malformed, 2 new proteins), `ImportJobDatabaseListenerTest`, Angular import page tests | pass: 2 stored, 1 existing, 1 invalid |
| 2026-12-23 | 2.1, 2.2, 2.4 | `mvn -f backend\pom.xml -pl services/import-service -am test` | 137 import-service tests pass |
| 2026-12-23 | 2.1, 2.2, 2.4 | `ng test --watch=false`, `ng build` | 782 tests pass, build succeeds |
| 2026-12-23 | 2.3 | `FileTypeValidatorTest`, Angular import page tests: a `.tsv` file is refused | pass |
| 2026-12-23 | 2.5 | `ImportRetryIntegrationTest` (3 new scenarios on the real job: upload kept for the restart then deleted, recovered job stays `COMPLETED`, missing upload keeps the original error) before and after the change | all 3 failed before, pass after |
| 2026-12-23 | 2.5 | `ImportUploadCleanupTest` (age limit, other files, running import, missing folder) | pass |
| 2026-12-23 | 2.3, 2.5 | `mvn -f backend\pom.xml -pl services/import-service,services/export-service -am test` | all pass: common-starter 193, import-service 140, export-service 63 |
| 2026-12-23 | 2.3, 2.5 | `ng test --watch=false`, `ng build` | 782 tests pass, build succeeds |
| 2026-12-24 | 3.1 | `CatalogCacheEvictionConsumerTest` (real event on embedded Kafka, production cache managers on Redis), `AnalyticsCacheEvictorTest`, `MaterializedViewRefreshServiceTest` (caches cleared after the last view) | pass. Two of them also check that every `@Cacheable` name of the local providers is in the list to clear |
| 2026-12-24 | 3.2 | `ViewRefreshTransportTest` (embedded Kafka: 12 failed refreshes, then a success) | passes: 13 deliveries, marked as processed only after the last. Fails without the new error handler, because the default one gives up after 10 attempts |
| 2026-12-24 | 3.3 | One controller test per row of GAP-08 before and after the fix. `SavedFilterServiceTest` (`404` from gene-service) after the fix | the requests all returned `500` before, all pass after |
| 2026-12-24 | 3.1, 3.2, 3.3 | `mvn -f backend\pom.xml test` (all modules) | common-starter 193, gateway 18, audit 120, auth 126, analytics 81, import 145, export 68 pass. gene-service had one failure, see deviations; 344 pass after its fix |
| 2026-12-24 | 4.1 | `mvn -f backend\pom.xml -pl services/gene-service -am test`; `npm test` and `npm run build:prod` in `frontend/` | gene-service 344, common-starter 193, frontend 781 pass; the production build succeeds |
| 2026-12-24 | 4.3 | `bash -n` on `build-all.sh`; variable names in the config guide compared with `.env.example` | no syntax error, names match. `build-all.sh` was not run |
| 2026-12-24 | 4.2 | `ExportCleanupJobTest` (4 cases on PostgreSQL with real files) before and after the fix | all 4 failed before, pass after |
| 2026-12-24 | 4.2 | `mvn -f backend\pom.xml -pl services/export-service -am test` | 72 export-service tests pass |
| 2026-12-24 | 4.4 | Search the Java and TypeScript code for old sections of `overview.md`, `domain-model.md`, and `validation-rules.md` | none left; only comments changed |
| 2026-12-24 | 4.2, 4.4 | `mvn -f backend\pom.xml test`; `npm test` and `npm run build:prod` in `frontend/` | all pass: gene-model 3, common-starter 193, discovery 1, config 1, gateway 18, audit 120, auth 126, analytics 81, import 145, export 72, gene 344, frontend 781; the production build succeeds |
| 2026-12-24 | Coverage | `ExportJobIntegrationTest`: the real export job on PostgreSQL (4 formats, both providers, no data, a failing API, delete while running). `mvn -f backend/pom.xml -pl services/export-service -am test` | 80 export-service tests pass, line coverage from 72% to 91% |
| 2026-12-24 | 5.1 | `ExportJobIntegrationTest` (a protein is updated after the first page) before and after the fix | failed before (`P00001` twice, `P00003` missing), passes after |
| 2026-12-24 | 5.1 | `mvn -f backend/pom.xml -pl services/export-service -am test` | all pass: export-service 81, common-starter 193, gene-model 3 |
| 2026-12-24 | 5.2 | `ExportJobIntegrationTest`, `PostgresGeneSearchIntegrationTest`, `AnalyticsViewProteinRepositoryImplTest` (feature, GO aspect, and keyword filters) before and after the fix | 7 of 9 new cases failed before: exports gave 1 of 3 proteins, search pages gave 1 of 2, analytics counted 3 instead of 2. All pass after |
| 2026-12-24 | 5.2 | `mvn -f backend/pom.xml -pl services/export-service,services/analytics-service,services/gene-service -am test` | all pass: gene-model 3, common-starter 193, analytics 84, export 84, gene 347 |
| 2026-12-24 | Closing | Compose stack built from `5725e164`, with a new database and the files of `backend-config/`. A `.dat` file with 300 human kinases imported through nginx | all services healthy. 300 proteins stored; dashboard, gene list, and filtered analytics cached at 0 show the new numbers about 1 second after the import. A second import skips all 300. A `.tsv` returns `422` |
| 2026-12-24 | 5.2 | Same stack: totals of the search, its pages, the count, the filtered dashboard, and the export, compared with the file | equal for `DOMAIN` (256), `HELIX` (227), GO aspect `P` (296), and two keywords (300). `MOD_RES` gives 0 instead of 258, because the import loses it: GAP-25 |
| 2026-12-24 | 1.3 | Live UniProt response for `P04637`, then a remote import of it | `GoEvidenceType` is present on all 116 GO references, and 116 evidence codes are stored |
| 2026-12-24 | Closing | Edge, driven by Playwright: login, import of 50 mouse proteins, dashboard, gene list, protein page, analytics, exports | works, without console or HTTP errors. The dashboard goes from 301 to 351 proteins. The export wizard was not used; exports were created through the API |
| 2026-12-24 | 6.1, 6.2 | `FeatureTableProcessorTest`, `DescriptionProcessorTest`, `GeneNameProcessorTest`, `OrganismSourceProcessorTest`, `FileAndRemoteImportTest`, and `ImportRetryIntegrationTest` (features on PostgreSQL) before and after the fix | most new cases failed before, all pass after |
| 2026-12-24 | 6.2 | Both imports of 1,286 real proteins (300 human kinases and 986 varied entries) compared field by field with a temporary test | names, genes, organism, and features are equal for all of them. The fields that still differ are in GAP-27 |
| 2026-12-24 | 6.1, 6.2 | `mvn -f backend/pom.xml test`; `ng test --watch=false` | all pass: gene-model 4, common-starter 193, discovery 1, config 1, gateway 18, audit 120, auth 126, analytics 84, import 174, export 84, gene 347, frontend 782 |
| 2026-12-24 | 6.1 | Compose stack with the new code and an empty catalog: import of the same 300 kinases | all 22,035 features are stored, with the same number per type as the file (before: 13,959). `MOD_RES` gives 258 in the search, its pages, the count, the dashboard, and the export |
| 2026-12-24 | 6.2 | Same stack: remote import of `P04637` after the file import | one organism on the dashboard, every feature type is a code, no evidence tag in a name |
| 2026-12-24 | 7.1 | `FeatureTypeFilterTest` in common-starter (6 cases) and gene-service (7 cases) before and after the fix | all 13 failed before, all pass after |
| 2026-12-24 | 7.1 | `mvn -f backend/pom.xml test` | all modules pass: common-starter 198, import 174, export 84, analytics 84, gene 354 |
| 2026-12-24 | 7.1 | Compose stack with the new code and the live UniProt API: reviewed human proteins (20,429) filtered by feature type | `MOD_RES` and `Modified residue [FT]` both give 9,495, `HELIX` 8,244, `SITE` 1,597. `MOD_RESIDUE` and `Pathway` give `422` |
| 2026-12-24 | 7.1 | Same stack: remote import with a saved filter (`AKT1`, human) | with `MOD_RES`: 2 proteins stored. With an unknown type: the job fails and stores nothing |
| 2026-12-26 | 8.1 | `FeatureTypeCodesTest` (14 cases), `PostgresGeneSearchIntegrationTest` (including `Domain [FT]` and the `Any` group), `AnalyticsViewProteinRepositoryImplTest` and `ExportJobIntegrationTest` (including `Domain [FT]`) before and after the fix | 16 failed before (12 in `FeatureTypeCodesTest`, 2 in `PostgresGeneSearchIntegrationTest`, 1 in `AnalyticsViewProteinRepositoryImplTest`, 1 in `ExportJobIntegrationTest`), all pass after |
| 2026-12-26 | 8.1 | `mvn -f backend/pom.xml clean test` | all pass: gene-model 4, common-starter 211, discovery 1, config 1, gateway 18, audit 120, auth 126, analytics 85, import 174, export 85, gene 356 |
| 2026-12-26 | Closing | Compose stack check of phase 8 (8.1d) and browser check of the export wizard | skipped, as allowed by the handoff: phase 8 is covered by the automated tests above; exports were created through the API in the earlier browser check |

**Coverage** (lines, JaCoCo, 2026-12-24): analytics 93%, audit 99%, auth 96%, export 91%, import 92%. Gene-service has 52% and is not part of this ticket, see deviations. The libraries and the frontend are not measured.

**Deviations:**

- **Extra fix in 1.4.** Every file import failed when its step started, because the job parameter `filterId` could not be empty and file imports have none. It is now optional.
- **New gap.** GAP-16 was found while testing 1.4 and added as task 1.7.
- **1.7 had two causes.** (1) After a rollback, Spring Batch writes the same objects again, and they still held the IDs of the rolled-back attempt, so Hibernate merged them as existing rows. `ProteinAggregateItemWriter` now clears those IDs. (2) Spring Batch writes all items of a rolled-back chunk in one transaction, and PostgreSQL aborts it at the first rejected entry. The writer now writes each call in its own transaction.
- **Not covered by 1.7.** Only `ConstraintViolationException` and `StaleObjectStateException` are skippable. Other database errors (for example text with a NUL byte, `DataException`) still fail the job.
- **1.3 and the test schema.** The import-service tests build their schema from the entities, so the generated `protein_go_term` has no `evidence_code`. The integration test adds the column. The real table has it since gene-service migration V1, and the gene-service test runs on that migration.
- **Not covered by 1.3.** The gene-service merge endpoint (`ProteinEntryUpsert`, `GoTermUpsert`, ARCH-002 P4) does not carry the evidence code, and import-service does not use it yet. Add the code there when ARCH-002 P5 moves imports onto it.
- **2.4 reports two counts.** Existing proteins and invalid entries are counted separately, because only the second one points to a problem in the file.
- **New gaps from phase 2.** GAP-17 (uploads were never deleted, which mattered more once each one had its own name) became task 2.5. GAP-18 (a completed import can show less than 100%) is not planned yet.
- **Extra fix in 2.5.** At startup, `JobRecoveryRunner` looked at every execution of the last import. One that had failed and then been restarted successfully was marked `FAILED` at the next startup. It now looks only at the latest execution.
- **Status code for `.tsv`.** The API refuses it with `500` until GAP-08 (task 3.3) is fixed. The import page refuses it before the upload.
- **Wrong GO lines are skipped.** A `DR   GO;` line without a GO id or a `P`, `F`, or `C` aspect is a malformed record: the entry is skipped and counted, like other malformed entries.
- **3.1 also clears the caches after a failed refresh.** The views that succeeded and the live queries have new data, so waiting for the failing view would hide it.
- **Not covered by 3.1.** Reads use the replica. A request that reads a lagging replica just after the caches are cleared can cache old data again, for up to 6 hours.
- **3.2 retries without a limit,** every 60 seconds (`APP_VIEW_REFRESH_REDELIVERY_INTERVAL_MS`). A view that can never be refreshed blocks later import events of the same partition. They lose nothing, because every event refreshes the same views.
- **3.3 error body.** The `422` for an unsupported file now has the standard error body instead of plain text.
- **3.3 autocomplete.** An unknown autocomplete field also returns `400` now, because it goes through the same dispatcher.
- **3.3 and export.** Creating an export with an unknown `X-Data-Provider` still falls back to `postgres`, as before. It never returned `500`.
- **New gap from phase 3.** GAP-19 lists more client mistakes that return `500`. It is not planned yet.
- **Missed in phase 2.** `FreshDatabaseMigrationTest` in gene-service still expected one import-service migration and failed since V2 was added (task 2.1). Fixed on 2026-12-24.
- **4.1 keeps the audit action `DATA_EXPORT_CSV`.** Nothing writes it any more, but audit-service reads stored actions by name, so old rows need it.
- **4.1 and the old URL.** `POST /api/genes/export-csv` still returns `500`, like every unknown URL. This is now a row of GAP-19.
- **4.3 and OPS-002.** That ticket required `run-all-docker.sh` to stay. Its overview now points to the start order in local development.
- **4.2 retention.** Files and records are now removed 30 days after the deletion, as the code comments already said. Before, they were removed at the next run, 0 to 30 days after it. `APP_EXPORT_CLEANUP_RETENTION_DAYS` keeps its name, and its default in the code is now 30 instead of 1, like the configuration.
- **4.2 failed removals.** When files could not be deleted, the record was removed anyway and the files stayed forever. The record is now kept and tried again at the next run.
- **4.4 import job comment.** The comment on `UniProtImportJobConfig` also said that the writer overwrites entries and refreshes the views. It now describes what the step does.
- **Coverage of gene-service (decided 2026-12-24)** moves to [ARCH-002](../ARCH-002/plan.md), which is still changing that service and has the same 80% target for it.
- **New gaps from the export job test.** GAP-20 to GAP-22. GAP-20 became task 5.1. GAP-21 and GAP-22 are not planned yet.
- **5.1 order.** The export always uses the ID order. The sort field of the filter is still ignored, as before.
- **5.1 new gap.** GAP-23, found while testing the filters: the feature and GO aspect filters can drop proteins for another reason. It became task 5.2.
- **5.1 unstable test.** `deletingARunningExportStopsItsJob` sometimes failed, because it checked the pipeline before the job listener had ended it. It now waits for both.
- **5.2 `EXISTS` instead of `distinct`.** The gap proposed `distinct`. That repairs the export and the search, but not the filtered analytics, which count and average in SQL. The filters now use an `EXISTS` subquery, as the cross-reference filter already did.
- **5.2 filtered analytics and keywords.** GAP-23 did not mention them. The filtered analytics use the same filters and counted proteins twice too. The keyword filter had `distinct`, so only its analytics were wrong.
- **5.2 new gap.** GAP-24, found by reading the search code: a sort on a field that is not unique has no fixed order between pages. Not planned yet.
- **New gaps from the closing checks.** GAP-25 and GAP-26: file imports lose features and store some values differently from remote imports. They became phase 6. An export without `X-Data-Provider` returns `500`; this is a new row of GAP-19.
- **6.1 malformed features.** A feature line that cannot be read makes the entry malformed: it is skipped and counted, like other malformed entries. Before, the feature was dropped without a trace. It happened in none of the 1,286 proteins.
- **6.1 unknown positions.** They are stored as empty. The gene API returns `null` for them instead of `0`, and the protein page and the exports show `?`.
- **6.1 isoforms.** A position on another isoform (`O76039-1:923`) is stored without the isoform, as the UniProt API mapping already did.
- **6.2 remote notes.** The UniProt API sends the changed sequence apart from the note. The remote import now stores both, as the file does: `R -> C (in dbSNP:rs1)`. Evidence also keeps its source: `ECO:0000269|PubMed:123`.
- **6.2 live UniProt view.** It still shows the names of the UniProt API, such as `Modified residue`. Only stored proteins use the codes.
- **6.2 new gaps.** GAP-27 (comments, publications, and other fields that still differ), GAP-28 (feature filter in UniProt mode), and GAP-29 (names of unreviewed proteins). GAP-28 became phase 7, the others are not planned yet.
- **7.1 was worse than GAP-28 said.** Every feature filter in UniProt mode failed with `500`, also with a suggested name. The UniProt list has groups without feature fields, two of them at the top level. These were stored without a name, and the filter failed on them.
- **7.1 new gaps.** GAP-30 (UniProt names in the catalog filter) and GAP-31 (reason of a failed remote import). GAP-30 became phase 8, GAP-31 is not planned yet.
- **8.1 translates the filter, not the suggestions.** Suggesting codes would not repair filters that are already saved, and the codes are harder to read than the names.
- **8.1 names and groups.** Of the 41 names in the UniProt list, 5 differ from the names of the UniProt API (`Other` is `SITE`), and 3 are groups. The content of the groups was checked in 2026-12-24 with live counts of reviewed proteins: no protein is in a group without one of its types, or the other way around. The table is fixed in the code, so a catalog search does not need the UniProt API. A new UniProt group must be added by hand.
- **8.1 unknown types.** In the catalog they still find nothing, without an error, because a new UniProt type is stored under its own name. UniProt mode returns `422`.

## Before deploying

- `POST /api/genes/export-csv` is gone. The checked-in frontend never called it from a page; check that no other API client does.
- **Publish `backend-config/` to Gitea.** The config server reads its files from Gitea, and `backend-config/` is the source. The local copy in `gitea/config-repo` is out of date, not only because of this ticket. Compared on 2026-12-26; what the Gitea server itself has was not checked:
  - `gene-service*.yml` and `audit-service*.yml` are missing.
  - `app.legacy-catalog` is missing for import, export, and analytics. Without it, the shared catalog classes of common-starter are not loaded.
  - `common.service-token` is missing for import and export. Without it, their calls to gene-service carry no service token.
  - `import-service.yml` still has `extensions: dat,tsv` and no `cleanup` settings. The cleanup then uses its defaults (7 days, once a day), and a `.tsv` sent directly to the API is still refused, but later in the upload.
  - `export-service.yml` has no cleanup `interval`, and `analytics-service.yml` no `redelivery-interval-ms`. Their defaults are fine.
  - `application.yml`, `api-gateway.yml`, `auth-service.yml`, and `auth-service-dev.yml` differ too. Compare them before you copy.
- Start with an empty catalog, or empty it before the first import. Proteins imported before phase 6 keep missing features and wrong names, because existing proteins are skipped.
- The gene API can now return `null` for `startPos` and `endPos`. The frontend handles it; check other API clients.
- Search and filtered analytics results stay in Redis for up to 6 hours. After the deployment, clear the `geneSearch` and `filtered-*` caches, or the wrong numbers of GAP-23 stay visible until they expire.
- Deploy the backend before the frontend, or both together: older backends require the `strategy` parameter that the new frontend no longer sends.
- Gene-service is now a Kafka consumer (group `gene-cache-evictors`). On its first start it reads the old import events and clears its caches, which is harmless.
- `redelivery-interval-ms` is new in `backend-config/analytics-service.yml`. Without it the default is 60 seconds.
- Export cleanup: `APP_EXPORT_CLEANUP_INTERVAL` is new (default once a day). The first start removes every export that was deleted more than 30 days ago, including the ones missed earlier.
- Migration V2 of import-service drops `import_job.strategy`. An older import-service cannot run on the migrated database.
