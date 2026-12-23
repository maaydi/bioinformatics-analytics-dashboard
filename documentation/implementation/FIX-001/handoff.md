# FIX-001: Handoff

[Plan](plan.md) | [Open decisions](analyse.md) | [Overview](overview.md) | [Known gaps](../../known-gaps.md)

State on 2026-12-23. The plan stays the source of truth for tasks and test evidence. Delete this file when the ticket is closed.

## Where we are

- Branch `implementation/arch-002`, last commit `5f336746`. 14 commits are not pushed.
- **Phase 1 (import data) and phase 2 (import options) are done and committed.** Phases 3 and 4 have not started.
- `gitea/` is untracked on purpose: it is a separate git repository. Do not commit it.

| Commit | Tasks |
|---|---|
| `19ae6928` | 1.4 |
| `050868ce` | 1.7 |
| `04ef6a30` | 1.1 |
| `d0ae1b0e` | 1.2 |
| `607b59fb` | 1.3 |
| `945bbca7` | 2.1, 2.2, 2.4 |
| `5f336746` | 2.3, 2.5 |

Last test run: common-starter 193, import-service 140, export-service 63, frontend 782, all passing. All backend modules compile, and the frontend builds. gene-service last ran for task 1.3 (341 passing); since then only its test configuration changed.

## Next: phase 3

Nothing blocks it. Start with task 3.1. Both questions were decided on 2026-12-23:

| Question | Decision | Tasks |
|---|---|---|
| Q4: fix caches and view refresh now, or wait for ARCH-002 P6? | **Small fix now:** clear the caches after the refresh, and do not acknowledge a failed refresh | 3.1, 3.2 |
| Q6: audit search without `page` or `size`: `400` or defaults? | **Defaults**, like the other list endpoints | 3.3 |

Phase 4 needs Q7 (remove the CSV export stub?) for 4.1 and Q8 (delete the old scripts?) for 4.3. Tasks 4.2 and 4.4 are not blocked.

GAP-18 (a completed import can show less than 100%) is not planned yet. It is a small change in `ImportJobMapper`, now that skipped entries are counted.

## Not verified yet

- Nothing from phase 1 or 2 has run on the Compose stack. The protein page and the import page were not opened in a browser.
- The key `GoEvidenceType`, used for the evidence code in remote imports, was not checked against a live UniProt response. Check it before the first remote import.
- Coverage was not measured. The ticket needs 80% or more to close.

## Before deploying

- `gitea/config-repo/import-service.yml` still has `extensions: dat,tsv` and no `cleanup` settings. Copy the change from `backend-config/import-service.yml` if that repository serves the configuration. Without it the cleanup uses its defaults (7 days, once a day), and a `.tsv` sent directly to the API is still refused, but later in the upload.
- Deploy the backend before the frontend, or both together: older backends require the `strategy` parameter that the new frontend no longer sends.
- Migration V2 of import-service drops `import_job.strategy`. An older import-service cannot run on the migrated database.

## Working notes

- Run import-service tests with `mvn -f backend\pom.xml -pl services/import-service -am test`. Docker must be running.
- `ImportRetryIntegrationTest` runs the real import job on PostgreSQL. Add import scenarios there. Its schema comes from the entities, not from the migrations; `ImportJobMigrationTest` covers the migrations.
- Per task: write a failing test, fix, add a verification row to the plan, remove the gap from known-gaps, and update the service page.
