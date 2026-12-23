# FIX-001: Open decisions

[Overview](overview.md) | [Plan](plan.md)

Each question blocks only the tasks named in its row. The recommendation is a proposal until someone fills in the decision.

| # | Question | Recommendation | Blocks | Decision |
|---|---|---|---|---|
| Q1 | Support TSV or remove it? (GAP-05) | **Remove it.** It has never worked, and `.dat` and remote import cover the need | 2.3 | Open |
| Q2 | What to do with proteins already stored under a wrong accession? (GAP-01) | **Import them again** into an empty catalog. The primary accession was not kept, so SQL alone cannot repair the rows. If the catalog cannot be emptied, look up the accession by `entry_name`, which is stored | 1.6 | Open |
| Q3 | Store the GO evidence code or drop the column? (GAP-14) | **Store it.** The `DR   GO;` line contains it. Check that the remote response does too | 1.3 | Open |
| Q4 | Fix caches and refresh now, or wait for ARCH-002 P6? (GAP-06, GAP-09) | **Small fix now**: clear caches after the refresh, and do not acknowledge a failed one. P6 replaces the refresh path but has no date | 3.1, 3.2 | Open |
| Q5 | Fix the in-memory lookups now, or wait for ARCH-002 P5? (GAP-04) | **Small fix now**, for the same reason: remember a value only after its write is committed | 1.4 | Open |
| Q6 | Audit search without `page` or `size`: `400` or defaults? (GAP-08) | **Defaults**, like the other list endpoints | 3.3 | Open |
| Q7 | Remove the CSV export stub or implement it? (GAP-07) | **Remove it.** Export pipelines already produce CSV | 4.1 | Open |
| Q8 | Fix or delete the old scripts? (GAP-11) | **Delete** those that [local development](../../local-development.md) already replaces | 4.3 | Open |

## Already decided

- **GAP-15 (2026-12-23):** remove the import strategy. There is one fixed policy, shown on the import page. A choice between "add new only" and "add and update" was rejected, because ARCH-002 would replace that logic.

## Risks

- **Data migration (task 1.5).** It rewrites `protein_keyword` and `protein_go_term`, which can be large. Test it on a copy with realistic volume, and take a backup first. Refresh the analytics views afterwards.
- **Order.** Deploy the parser fixes before the data migration. Otherwise the next import creates the duplicates again.
- **API change (task 2.1).** Older Angular builds still send `strategy`. Deploy the backend first, or both together.
- **Evidence.** Gaps marked *code* in the backlog were found by reading, not by running. Reproduce each one with a failing test before fixing it.
