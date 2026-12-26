# FIX-001: Fix the known gaps

[Implementation plans](../README.md) | [Plan](plan.md) | [Open decisions](analyse.md) | [Known gaps](../../known-gaps.md)

**Status:** `in-progress`

## Description

Fix the open defects in [known gaps](../../known-gaps.md). That page explains each problem, its impact, and where to start in the code. This page says what must be true when the ticket is done.

GAP-02 (saved filter ownership) and GAP-03 (test accounts) were fixed before this ticket and are not part of it.

## Acceptance criteria

### Import data is correct

| AC | Gap | Criterion |
|---|---|---|
| AC-1 | GAP-01 | An entry with several `AC` lines is stored under the first accession of its first `AC` line |
| AC-2 | GAP-13 | A keyword is stored once, without evidence tags, even when a tag wraps to the next line |
| AC-3 | GAP-14 | File and remote imports of the same protein give the same GO terms, and no GO cross-references |
| AC-4 | GAP-13, GAP-14 | *Dropped on 2026-12-23:* no cleanup migration, because the next deployment starts with an empty database |
| AC-5 | GAP-04 | After a failed write, a retry imports the missing proteins, keywords, and GO terms without a restart |
| AC-17 | GAP-14 | The GO evidence code is stored and shown on the protein page |
| AC-18 | GAP-16 | An entry rejected by the database is skipped and counted. The other entries are stored |
| AC-22 | GAP-25 | Every feature in a file is stored with its own complete note, ID, and evidence, whatever its position format |
| AC-23 | GAP-26 | File and remote imports of the same protein give the same names, organism, and features. Feature types use the codes of the UniProt text format, such as `MOD_RES` |

### Import behavior is clear

| AC | Gap | Criterion |
|---|---|---|
| AC-6 | GAP-15 | `strategy` is gone from the Angular call, the endpoint, the job record, and the tests |
| AC-7 | GAP-15 | Uploads are stored under a server-generated name inside the upload folder. The original name is kept for display |
| AC-8 | GAP-15 | The import page says what happens to existing proteins, and the job reports how many were skipped |
| AC-9 | GAP-05 | A `.tsv` file is refused at upload, and the UI does not offer it |
| AC-19 | GAP-17 | The upload of a completed import is deleted. Uploads of failed imports are deleted after a set time |

### Results and errors are right

| AC | Gap | Criterion |
|---|---|---|
| AC-10 | GAP-06 | Dashboards, search, and protein detail show new data after an import, without waiting for the cache to expire |
| AC-11 | GAP-09 | A failed view refresh is retried or can be triggered again, and is never recorded as processed |
| AC-12 | GAP-08 | Each request listed in GAP-08 returns its expected `4xx` status, or a documented default |
| AC-20 | GAP-20 | A protein that is updated during a catalog export does not make the export repeat or miss proteins |
| AC-21 | GAP-23 | A protein with several matching features, GO terms, or keywords is exported, found, and counted once, also in the filtered analytics |
| AC-24 | GAP-28 | In UniProt mode, the feature filter accepts UniProt names and catalog codes, and refuses an unknown type with `422` |
| AC-25 | GAP-30 | A saved filter with a feature type of the UniProt list, including its groups, also works on the catalog: search, filtered analytics, and export |

### Cleanup

| AC | Gap | Criterion |
|---|---|---|
| AC-13 | GAP-07 | The CSV export stub and its unused Angular method are removed, or the endpoint works |
| AC-14 | GAP-10 | Export cleanup has separate settings for age and schedule, and catches deletions missed while the service was down |
| AC-15 | GAP-11 | Every script in `devops/scripts/` works or is deleted, and the config guide matches `.env.example` |
| AC-16 | GAP-12 | No code comment cites a moved documentation section. Applied SQL migrations are left alone |

### Every fix

- Unit tests cover the new code. Changed routes also have integration tests for success and failure.
- Coverage is 80% or more in each changed service. Exception: gene-service, whose coverage is part of [ARCH-002](../ARCH-002/plan.md).
- The gap is removed from [known gaps](../../known-gaps.md) and the affected pages are updated in the same change.

## Out of scope

- Updating proteins that are already in the catalog. [ARCH-002](../ARCH-002/plan.md) delivers that merge.
- Moving import writes to gene-service (ARCH-002 P5) and the new analytics refresh (ARCH-002 P6).
