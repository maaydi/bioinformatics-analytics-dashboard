# Contribution rules

Start at the [developer documentation](README.md) and read the owning service page and relevant references before changing code. The [historical backlog](plan.md) and implementation tickets explain past decisions; they do not describe current behavior. When documentation and code disagree, trust the code and fix the documentation.

## Engineering standards

- **Backend:** Keep controllers thin, use constructor injection and clear service/repository boundaries, and use DTOs, Bean Validation, and shared exception handling for API contracts. Keep HTTP status, pagination, filtering, and authorization explicit. Check transaction boundaries and avoid N+1 queries; use MapStruct where repetitive mapping warrants it.
- **Frontend:** Use typed, standalone, feature-organized components and services for HTTP. Keep logic out of templates, reuse components and SCSS tokens, and use reactive forms and the existing state patterns. Handle loading, empty, and error states and keep interactions accessible; see the [UI guide](DESIGN-SYSTEM-QUICK-REF.md).
- **Database and events:** Respect [schema ownership](domain-model.md), constraints, and useful indexes. Add a Flyway migration in the owning service instead of editing an applied script. Do not make destructive changes without approval. Use [event contracts](event-catalog.md) for producer and consumer changes; distinguish current behavior from proposed designs.
- **Scope:** Clarify requirements and significant tradeoffs before implementing; prefer straightforward, testable changes and existing patterns. Fix directly related code and docs together.

## Ticket workflow

For an implementation ticket, record the acceptance criteria in `documentation/implementation/<Ticket-ID>/overview.md` and the task breakdown in `plan.md` before coding. When requirements are ambiguous, record the analysis in `analyse.md` and resolve it before implementation. Update `plan.md` with status, dated verification evidence, coverage, and deviations.

## Done means

- New code has unit tests, including backend service/repository behavior and Angular service/component behavior as relevant. New routes have integration coverage for success and failure, including changed authorization. Check accessibility on changed UI.
- Contract changes update backend DTOs and matching Angular types, services, and tests. Update the [HTTP](api-contract.md), [validation](validation-rules.md), [data](domain-model.md), [event](event-catalog.md), or [security](architecture/security.md) page in the same change. Remove fixed items from [known gaps](known-gaps.md), and add new ones there, not on service pages.
- Run the relevant checks from [local development](local-development.md) or the [CI workflow](../.github/workflows/app-tests.yml). For implementation tickets, record coverage from backend JaCoCo and Angular's `npm run coverage`; coverage below 80% blocks ticket closure.
