# Project overview moved

Start at the [developer index](README.md). This page remains because code comments and tickets refer to its old section numbers:

| Old section | Now in |
|---|---|
| §4 Pages and routes | [Frontend routes](services/frontend.md#routes) |
| §12 Non-functional requirements | [Below](#12-non-functional-requirements-nfrs) |
| §13 Authorization matrix | [Security](architecture/security.md#authorization-matrix) |
| §14 Import specification | [Import service](services/import-service.md) |
| User stories and acceptance criteria | [Historical backlog](plan.md) |

## 12. Non-Functional Requirements (NFRs)

These are the original planning targets. They have not been verified by benchmarks.

| Area | Target |
|---|---|
| Search and detail | List (up to 500,000 entries) and detail within 1 s p95; filtered search within 2 s p95 |
| Dashboard and charts | KPIs and view-backed charts within 500 ms |
| Export | CSV within 5 s; the original documents disagree on the row count |
| Scale | Full Swiss-Prot import, catalog of 2 million rows, 50 concurrent users |
| Browsers | Chrome, Firefox, and Edge: latest and two versions back. Safari: latest and one back |
| Availability | 99.5%, excluding scheduled maintenance |
| Security | TLS 1.2 or newer; OWASP Top 10 covered |
