# FIX-001: Open decisions

[Overview](overview.md) | [Plan](plan.md)

Each question blocks only the tasks named in its row. The recommendation is a proposal until someone fills in the decision.

| # | Question | Recommendation | Blocks | Decision |
|---|---|---|---|---|
| Q1 | Support TSV or remove it? (GAP-05) | | | **Remove it** (2026-12-23). It has never worked, and `.dat` and remote import cover the need |
| Q2 | Repair rows stored before the fixes? (GAP-01, GAP-13, GAP-14) | | | **No** (2026-12-23). The next deployment starts with an empty database |
| Q3 | Store the GO evidence code or drop the column? (GAP-14) | | | **Store it** (2026-12-23). It is relevant: the protein page already has a column for it, always empty today |
| Q4 | Fix caches and refresh now, or wait for ARCH-002 P6? (GAP-06, GAP-09) | | | **Small fix now** (2026-12-23): clear caches after the refresh, and do not acknowledge a failed one. P6 replaces the refresh path but has no date |
| Q5 | Fix the in-memory lookups now, or wait for ARCH-002 P5? (GAP-04) | | | **Fix now** (2026-12-23). Done, see task 1.4 |
| Q6 | Audit search without `page` or `size`: `400` or defaults? (GAP-08) | | | **Defaults** (2026-12-23), like the other list endpoints |
| Q7 | Remove the CSV export stub or implement it? (GAP-07) | **Remove it.** Export pipelines already produce CSV | 4.1 | Decided 2026-12-24: remove |
| Q8 | Fix or delete the old scripts? (GAP-11) | **Delete** those that [local development](../../local-development.md) already replaces | 4.3 | Decided 2026-12-24: delete |

## Already decided

- **GAP-15 (2026-12-23):** remove the import strategy. There is one fixed policy, shown on the import page. A choice between "add new only" and "add and update" was rejected, because ARCH-002 would replace that logic.

## Risks

- **Order.** Finish phase 1 before the first import on the new database. Nothing repairs the rows that an earlier import would create.
- **API change (task 2.1).** Older Angular builds still send `strategy`. Deploy the backend first, or both together.
- **Evidence.** Gaps marked *code* in the backlog were found by reading, not by running. Reproduce each one with a failing test before fixing it.
