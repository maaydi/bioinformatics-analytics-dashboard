# FIX-001: Handoff

[Plan](plan.md) | [Open decisions](analyse.md) | [Overview](overview.md) | [Known gaps](../../known-gaps.md)

State on 2026-12-26. The plan stays the source of truth for tasks and test evidence. Delete this file when the ticket is closed.

## Where we are

- Branch `implementation/arch-002`. The commits below are on `origin`.
- **Phases 1 to 7 are done.** Phase 8 (GAP-30) has its code and tests. Its documentation is not finished.
- **Phases 7 and 8 are not committed.** Everything is in the working tree, see "Files to commit".
- The closing checks are done for phases 1 to 7. The ticket is still `in-progress`.
- `gitea/` is untracked. It is a separate git repository: do not commit it.

| Commit | Tasks |
|---|---|
| `d099d11e` | 1.4 |
| `bff41a2e` | 1.7 |
| `42d85484` | 1.1 |
| `1230090f` | 1.2 |
| `c8c0ae95` | 1.3 |
| `861f1dcf` | 2.1, 2.2, 2.4 |
| `8ee58bac` | 2.3, 2.5 |
| `653669e9` | 3.1, 3.2 |
| `07e07ade` | 3.3 |
| `44b7b1b6` | 4.1 |
| `e7c9e75b` | 4.3 |
| `22aad73b` | 4.2 |
| `2f9b4980` | 4.4 |
| `8d1a8b29` | Export job test, coverage |
| `3da4d3c6` | 5.1 |
| `5725e164` | 5.2 |
| `8e1aa677`, `b905b576` | 6.1, 6.2 |

**Tests.** The backend test reports of 2026-12-24, 16:57 to 17:04, are newer than the last code change of phase 8. All 11 modules pass, without failures or skipped tests. The plan does not have this result yet. The frontend (782 tests) passes with phase 6 and did not change after it.

## What is missing

| # | Missing | Blocks closing |
|---|---|---|
| 1 | Commit of phase 7 | Yes |
| 2 | Test result of phase 8 in the plan, and task 8.1 set to `done` | Yes |
| 3 | GAP-30 is still listed as "Not planned" in [known gaps](../../known-gaps.md) | Yes |
| 4 | Commit of phase 8 | Yes |
| 5 | Ticket status, and the removal of this file | Yes |
| 6 | Check of phase 8 on the Compose stack. Phase 7 had one, phase 8 only has automated tests | No |
| 7 | Browser check of the export wizard. Exports were only created through the API | No |
| 8 | Configuration in Gitea, see "Before deploying" | No, but it blocks the deployment |

## Next steps

### 1. Commit phase 7 (GAP-28)

1. `FeatureTypeCodesTest.java` is staged but belongs to phase 8. It does not compile without the phase 8 code. Unstage it first:
   `git restore --staged backend/libs/common-starter/src/test/java/com/bioinformatics/common/uniprot/FeatureTypeCodesTest.java`
2. Review and stage the phase 7 files of the table below.
3. Commit, for example `ARCH-002 P4 - Fix - accept catalog feature codes in UniProt searches (GAP-28)`.

### 2. Finish phase 8 (GAP-30)

`FeatureTypeCodes.fromFilter` translates a filter value to the stored codes. Both catalog copies of `GeneSpecification` use it.

- **8.1a** Run `mvn -f backend/pom.xml clean test` once more, to get the counts for the plan. Docker must be running. Use `clean`: the report folders of export and import still hold results of two deleted temporary tests (`TmpProbeTest`, `TmpCompareTest`). Without those, the last run gives gene 356, import 174, audit 120, auth 126, export 85, analytics 85, gateway 18, gene-model 4, config 1, and discovery 1. Take the common-starter count from the new run: its reports do not agree with each other.
- **8.1b** Add two rows to the verification table of the [plan](plan.md), and set task 8.1 to `done`:
  - The new cases before and after the fix: 16 failed before (12 in `FeatureTypeCodesTest`, 2 in `PostgresGeneSearchIntegrationTest`, 1 in `AnalyticsViewProteinRepositoryImplTest`, 1 in `ExportJobIntegrationTest`), all pass after.
  - The complete run of 8.1a, with the count per module.
- **8.1c** Remove GAP-30 from [known gaps](../../known-gaps.md): the table row, and the details with their `gap-30` anchor. The [gene-service page](../../services/gene-service.md) already describes the new behavior.
- **8.1d** Optional, on the Compose stack with the new code:
  1. Clear the `geneSearch` and `filtered-*` caches.
  2. Save a filter with `Modified residue [FT]` in UniProt mode.
  3. Use it on the catalog: search, filtered dashboard, and export. Each must give the same total as `MOD_RES`. With only the 300 kinases of the closing check, that is 258.
  4. Repeat with a group, such as `Any`. Add the result to the plan.
- **8.1e** Commit, for example `ARCH-002 P4 - Fix - accept UniProt feature names in catalog searches (GAP-30)`.

### 3. Close the ticket

See "Before closing".

### Files to commit

Paths are shortened. No code file belongs to both phases.

| Phase | Module | Files |
|---|---|---|
| 7 | common-starter | `providers/uniprotkb/gene/specification/GeneSpecification.java`, `providers/uniprotkb/service/UniProtSearchFieldService.java` |
| 7 | common-starter, tests | `providers/uniprotkb/specification/FeatureTypeFilterTest.java` (new), `providers/uniprotkb/specification/GeneSpecificationTest.java` |
| 7 | gene-service | `providers/uniprotkb/gene/specification/GeneSpecification.java`, `providers/uniprotkb/service/UniProtSearchFieldService.java` |
| 7 | gene-service, tests | `providers/uniprotkb/FeatureTypeFilterTest.java` (new) |
| 7 | documentation | `known-gaps.md`, and `overview.md`, `plan.md`, and `handoff.md` of this ticket, as they are before 8.1b |
| 8 | common-starter | `uniprot/FeatureTypeCodes.java`, `gene/specification/GeneSpecification.java` |
| 8 | common-starter, tests | `uniprot/FeatureTypeCodesTest.java` (new), `gene/specification/GeneSpecificationTest.java` |
| 8 | gene-service | `catalog/specification/GeneSpecification.java` |
| 8 | tests of gene, analytics, and export | `PostgresGeneSearchIntegrationTest.java`, `AnalyticsViewProteinRepositoryImplTest.java`, `ExportJobIntegrationTest.java` |
| 8 | documentation | `services/gene-service.md`, and the changes of 8.1b and 8.1c |

## Gaps that are not planned yet

They do not block this ticket. Each one can become its own ticket. Impact and the exact end condition are in [known gaps](../../known-gaps.md). GAP-21 and GAP-24 were found by reading the code and never reproduced: start with a failing test.

| Gap | Problem | Start at | What to do | Priority | Size |
|---|---|---|---|---|---|
| GAP-21 | An export can start before it is saved | `ExportPipelineService.createPipeline` | Start the job after the commit | P2 | Small |
| GAP-24 | Sorted searches can repeat or miss proteins between pages. Did not happen with 351 proteins | `SearchRequestUtils.getRequestPage`, `PostgresGeneService.listGenes` | Add the ID as the last sort field. Test several pages of proteins with the same value | P2 | Small |
| GAP-27 | Comments and publications of file imports have missing spaces and extra text. Four smaller fields differ too | `CommentsProcessor`, the `Publication...` classes | **Decide first** which comments and which checksum (CRC64 or MD5) to keep. Join lines with `WrappedLines` | P2 | Medium |
| GAP-29 | Unreviewed proteins have no protein name | `DescriptionLines`, `UniProtEntryMapper.extractProteinFullName` | Store the first submitted name if there is no recommended one, in both imports | P2 | Small |
| GAP-22 | A failed export shows "Unable to process chunk" instead of the reason | `ExportJobLifecycleListener.extractFailureMessage` | Show the cause, without internal details such as SQL | P3 | Small |
| GAP-31 | A failed remote import shows the same message | `ImportJobDatabaseListener` | Same fix as GAP-22, do them together | P3 | Small |
| GAP-19 | Several client mistakes return `500`, including unknown URLs | `GlobalExceptionHandler` | One controller test per row of the gap. Some existing tests assert the current `500` and must change | P3 | Small |
| GAP-18 | A completed import can show less than 100% | `ImportJobMapper.calculateProgress` | Count skipped entries as processed | P3 | Small |

## Decisions made on 2026-12-24

- Q7: the CSV export stub is removed. Q8: the outdated scripts are deleted.
- Gene-service coverage (52%) moves to ARCH-002, which is still changing that service. Export-service was raised from 72% to 91%, so the coverage rule of this ticket is met.
- Task 5.2 uses `EXISTS` instead of the `distinct` that GAP-23 proposed, because `distinct` does not repair the filtered analytics. The reasons are in the plan, under deviations.
- Phase 6: stored feature types are the codes of the UniProt text format (`MOD_RES`), not the names of the UniProt API.

## Before closing

- Done on 2026-12-24, for phases 1 to 7: the Compose stack, the browser check, and the `GoEvidenceType` key. Results are in the plan.
- Not done: items 6 and 7 of "What is missing". Do them, or write in the plan that they were skipped.
- Set the status to `done` in [overview.md](overview.md), in [plan.md](plan.md), and in the [ticket list](../README.md), which shows it in two tables.
- Move "Before deploying" to a place that stays, such as the pull request. Then delete this file.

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

## Working notes

- Run import-service tests with `mvn -f backend\pom.xml -pl services/import-service -am test`. Docker must be running.
- `ImportRetryIntegrationTest` runs the real import job on PostgreSQL. Add import scenarios there. Its schema comes from the entities, not from the migrations; `ImportJobMigrationTest` covers the migrations.
- `ExportJobIntegrationTest` runs the real export job on PostgreSQL. Add export scenarios there.
- `PostgresGeneSearchIntegrationTest` runs the local search on PostgreSQL. Add search scenarios there, such as the test for GAP-24. `AnalyticsViewProteinRepositoryImplTest` does the same for the filtered analytics.
- `GeneSpecification` exists twice: gene-service uses its own copy, export and analytics use the one in common-starter. Change both.
- The UniProt filter also exists twice, under `providers/uniprotkb`. `FeatureTypeFilterTest` covers both copies.
- The UniProt API answers `429` after a burst of requests. Send live checks one at a time.
- `FileAndRemoteImportTest` reads one protein from a file and from a UniProt response, and compares the values. Extend it for GAP-27.
- Coverage per service is in `target/site/jacoco/jacoco.csv` after `mvn test`. Old test reports stay in `target/surefire-reports` until a `clean`.
- Per task: write a failing test, fix, add a verification row to the plan, remove the gap from known-gaps, and update the service page.
