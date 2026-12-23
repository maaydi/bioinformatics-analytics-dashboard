# FIX-001: Implementation plan

[Overview](overview.md) | [Open decisions](analyse.md) | [Known gaps](../../known-gaps.md)

**Status:** `not-started`. Work in phase order. Each phase can be reviewed and released on its own.

Finish phase 1 before the next large import: until then, every import adds rows that must be cleaned up later.

## Phase 1: Import data

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 1.1 | Use only the first accession of the first `AC` line | GAP-01 | AC-1 | | `not-started` |
| 1.2 | Join the `KW` lines, remove evidence tags, trim names | GAP-13 | AC-2 | | `not-started` |
| 1.3 | Turn `DR   GO;` lines into GO terms, not cross-references | GAP-14 | AC-3 | Q3 | `not-started` |
| 1.4 | Remember accessions, keywords, and GO terms only after the write is committed | GAP-04 | AC-5 | Q5 | `not-started` |
| 1.5 | Gene-service migration: merge duplicate keywords, move GO rows | GAP-13, GAP-14 | AC-4 | 1.2, 1.3 | `not-started` |
| 1.6 | Correct proteins stored under a wrong accession | GAP-01 | AC-1 | 1.1, Q2 | `not-started` |

**Tests:** a sample `.dat` file with two `AC` lines, a wrapped keyword tag, and GO lines; an import that fails once and is retried; the migration on a database that contains duplicates.

## Phase 2: Import options

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 2.1 | Remove `strategy` from the endpoint, job record, Angular call, and tests. Drop its column with an import-service migration | GAP-15 | AC-6 | | `not-started` |
| 2.2 | Store uploads under a server-generated name, keep the original name for display | GAP-15 | AC-7 | | `not-started` |
| 2.3 | Remove `.tsv` from the accepted types and the UI, or give it a parser | GAP-05 | AC-9 | Q1 | `not-started` |
| 2.4 | Explain the policy on the import page and report the skipped count | GAP-15 | AC-8 | | `not-started` |

**Tests:** controller tests for a refused type and for a file name containing `../`; Angular tests for the import page.

## Phase 3: Fresh results and correct errors

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 3.1 | Clear analytics caches after the refresh, and gene caches after an import | GAP-06 | AC-10 | Q4 | `not-started` |
| 3.2 | Do not acknowledge a failed refresh. Remove the unused `@Async` | GAP-09 | AC-11 | Q4 | `not-started` |
| 3.3 | Return the expected status for each request in GAP-08 | GAP-08 | AC-12 | Q6, 2.1 | `not-started` |

**Tests:** cached data before and after an import event; a refresh that fails and then succeeds; one controller test per row of GAP-08.

## Phase 4: Cleanup

| Task | What | Gap | AC | Needs | Status |
|---|---|---|---|---|---|
| 4.1 | Remove the CSV export stub and its Angular method | GAP-07 | AC-13 | Q7 | `not-started` |
| 4.2 | Give export cleanup its own schedule setting, and catch missed deletions | GAP-10 | AC-14 | | `not-started` |
| 4.3 | Fix or delete the old scripts, update the config guide | GAP-11 | AC-15 | Q8 | `not-started` |
| 4.4 | Update code comments that cite moved sections | GAP-12 | AC-16 | | `not-started` |

## Verification

Add one row per finished task.

| Date | Task | Command or check | Result |
|---|---|---|---|

**Coverage:** not measured yet. It must be 80% or more to close the ticket.

**Deviations:** none.
