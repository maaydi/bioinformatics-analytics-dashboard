# FIX-001: Handoff

[Plan](plan.md) | [Open decisions](analyse.md) | [Overview](overview.md) | [Known gaps](../../known-gaps.md)

State on 2026-12-24. The plan stays the source of truth for tasks and test evidence. Delete this file when the ticket is closed.

## Where we are

- Branch `implementation/arch-002`, last code commit `59d8cb77` (task 5.2). It was rebased onto `origin` on 2026-12-24, so the hashes below are new. The commits below are not pushed yet.
- **All planned tasks (phases 1 to 5) are done and committed.** The closing checks are done too, and found GAP-25 and GAP-26. The ticket is still `in-progress`.
- `gitea/` is untracked. It is a separate git repository: do not commit it.

| Commit | Tasks |
|---|---|
| `a08e7301` | 1.4 |
| `47d781ce` | 1.7 |
| `36c4daec` | 1.1 |
| `11ee002a` | 1.2 |
| `577485df` | 1.3 |
| `f994e067` | 2.1, 2.2, 2.4 |
| `765651d4` | 2.3, 2.5 |
| `ea285542` | 3.1, 3.2 |
| `0712efef` | 3.3 |
| `67fc414a` | 4.1 |
| `bfb065f7` | 4.3 |
| `cfc7526e` | 4.2 |
| `39cf594d` | 4.4 |
| `12855651` | Export job test, coverage |
| `48f26107` | 5.1 |
| `59d8cb77` | 5.2 |

Last test run (2026-12-24): all backend modules and the frontend pass at `39cf594d`. After task 5.2, export-service (84), analytics-service (84), gene-service (347), and their libraries were run again and pass. The other services and the frontend were not. Counts are in the plan.

## Next steps

1. Decide on GAP-25 and GAP-26 (below). The recommendation is to fix both in this ticket, as phase 6, before it is closed: the goal of phase 1 is correct import data before the first import, and existing proteins are never updated, so wrong rows stay until the catalog is emptied.
2. Then close the ticket, see "Before closing".

## Gaps that are not planned yet

Details are in [known gaps](../../known-gaps.md).

| Gap | Problem | Priority | Size |
|---|---|---|---|
| GAP-25 | A file import loses 37% of the features, and gives some of the others a wrong note | P1 | Small: `FeatureTableProcessor` |
| GAP-26 | File and remote imports store organism, names, and feature types differently | P1 | Medium: needs a decision on the feature type names |
| GAP-21 | An export can start before it is saved. Found by reading, not reproduced | P2 | Small: start the job after the commit |
| GAP-24 | Sorted searches can repeat or miss proteins between pages. Not reproduced, also not with 351 proteins | P2 | Small: add the ID as the last sort field |
| GAP-22 | A failed export shows "Unable to process chunk" instead of the reason | P3 | Small |
| GAP-19 | More client mistakes return `500`, including unknown URLs | P3 | Small: `GlobalExceptionHandler` |
| GAP-18 | A completed import can show less than 100% | P3 | Small: `ImportJobMapper` |

## Decisions made on 2026-12-24

- Q7: the CSV export stub is removed. Q8: the outdated scripts are deleted.
- Gene-service coverage (52%) moves to ARCH-002, which is still changing that service. Export-service was raised from 72% to 91%, so the coverage rule of this ticket is met.
- Task 5.2 uses `EXISTS` instead of the `distinct` that GAP-23 proposed, because `distinct` does not repair the filtered analytics. The reasons are in the plan, under deviations.

## Before closing

- Done on 2026-12-24: the Compose stack, the browser check, and the `GoEvidenceType` key. Results are in the plan. The export wizard was not opened in the browser.
- Set the status to `done` in [overview.md](overview.md) and in the [ticket list](../README.md), and delete this file.

## Before deploying

- `POST /api/genes/export-csv` is gone. The checked-in frontend never called it from a page; check that no other API client does.
- `gitea/config-repo/import-service.yml` still has `extensions: dat,tsv` and no `cleanup` settings. Copy the change from `backend-config/import-service.yml` if that repository serves the configuration. Without it the cleanup uses its defaults (7 days, once a day), and a `.tsv` sent directly to the API is still refused, but later in the upload.
- Search and filtered analytics results stay in Redis for up to 6 hours. After the deployment, clear the `geneSearch` and `filtered-*` caches, or the wrong numbers of GAP-23 stay visible until they expire.
- Deploy the backend before the frontend, or both together: older backends require the `strategy` parameter that the new frontend no longer sends.
- Gene-service is now a Kafka consumer (group `gene-cache-evictors`). On its first start it reads the old import events and clears its caches, which is harmless.
- `redelivery-interval-ms` is new in `backend-config/analytics-service.yml`. Without it the default is 60 seconds, so `gitea/config-repo` works unchanged.
- Export cleanup: `APP_EXPORT_CLEANUP_INTERVAL` is new (default once a day). The first start removes every export that was deleted more than 30 days ago, including the ones missed earlier.
- Migration V2 of import-service drops `import_job.strategy`. An older import-service cannot run on the migrated database.

## Working notes

- Run import-service tests with `mvn -f backend\pom.xml -pl services/import-service -am test`. Docker must be running.
- `ImportRetryIntegrationTest` runs the real import job on PostgreSQL. Add import scenarios there. Its schema comes from the entities, not from the migrations; `ImportJobMigrationTest` covers the migrations.
- `ExportJobIntegrationTest` runs the real export job on PostgreSQL. Add export scenarios there.
- `PostgresGeneSearchIntegrationTest` runs the local search on PostgreSQL. Add search scenarios there, such as the test for GAP-24. `AnalyticsViewProteinRepositoryImplTest` does the same for the filtered analytics.
- `GeneSpecification` exists twice: gene-service uses its own copy, export and analytics use the one in common-starter. Change both.
- Coverage per service is in `target/site/jacoco/jacoco.csv` after `mvn test`.
- Per task: write a failing test, fix, add a verification row to the plan, remove the gap from known-gaps, and update the service page.
